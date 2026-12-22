use adblock::lists::{FilterSet, ParseOptions};
use adblock::resources::{MimeType, Resource, ResourceType};
use base64::{engine::general_purpose::STANDARD, Engine as _};
use adblock::request::Request;
use adblock::Engine;
use jni::objects::{JObject, JString};
use jni::sys::{jint, jstring};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::Mutex;

// Android owns one browser filter repository for the process. Build the replacement
// outside the lock; no native pointers or lifetimes are exposed to the WebView.
static FILTER: Mutex<Option<Engine>> = Mutex::new(None);

fn build(text: String) -> Engine {
    let mut filters = FilterSet::new(false);
    filters.add_filter_list(text, ParseOptions::default());
    let mut engine = Engine::new_with_filter_set(filters);
    // Brave's resource API resolves only local, reviewed implementations. Filter lists
    // supply arguments, never executable resource bodies. Use function-style arguments.
    engine.use_resources([
        script("json-prune.js", "", include_str!("json-prune.js")),
        script("remove-class.js", "rc.js", include_str!("remove-class.js")),
    ]);
    engine
}

fn script(name: &str, alias: &str, source: &str) -> Resource {
    Resource {
        name: name.into(),
        aliases: if alias.is_empty() { vec![] } else { vec![alias.into()] },
        kind: ResourceType::Mime(MimeType::ApplicationJavascript),
        content: STANDARD.encode(source),
        dependencies: vec![],
        permission: Default::default(),
    }
}

fn cosmetic_json(engine: &Engine, url: &str, tokens: &str) -> String {
    let mut resources = engine.url_cosmetic_resources(url);
    if !resources.generichide && !tokens.is_empty() {
        let (classes, ids): (Vec<_>, Vec<_>) = tokens.lines().take(4096).partition(|s| !s.starts_with('#'));
        let generic = engine.hidden_class_id_selectors(classes, ids.iter().map(|id| &id[1..]), &resources.exceptions);
        resources.hide_selectors.extend(generic);
    }
    serde_json::json!({"selectors": resources.hide_selectors, "script": resources.injected_script}).to_string()
}

#[no_mangle]
pub extern "system" fn Java_com_shslabs_shstube_core_data_NativeFilter_cosmetics(
    mut env: JNIEnv, _: JObject, url: JString, tokens: JString,
) -> jstring {
    catch_unwind(AssertUnwindSafe(|| {
        let url: String = env.get_string(&url).ok()?.into();
        let tokens: String = env.get_string(&tokens).ok()?.into();
        let result = cosmetic_json(FILTER.lock().ok()?.as_ref()?, &url, &tokens);
        Some(env.new_string(result).ok()?.into_raw())
    })).ok().flatten().unwrap_or(std::ptr::null_mut())
}

fn boundary(f: impl FnOnce() -> Option<jint>) -> jint {
    catch_unwind(AssertUnwindSafe(f)).ok().flatten().unwrap_or(-1)
}

#[no_mangle]
pub extern "system" fn Java_com_shslabs_shstube_core_data_NativeFilter_install(
    mut env: JNIEnv, _: JObject, rules: JString,
) -> jint {
    boundary(|| {
        let next = build(env.get_string(&rules).ok()?.into());
        let count = next.get_debug_info().source_info.iter()
            .map(|source| source.network_filter_count).sum::<u32>();
        let old = FILTER.lock().ok()?.replace(next);
        drop(old);
        Some(count as jint)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_shslabs_shstube_core_data_NativeFilter_check(
    mut env: JNIEnv, _: JObject, url: JString, source: JString, kind: JString,
) -> jint {
    boundary(|| {
        let url: String = env.get_string(&url).ok()?.into();
        let source: String = env.get_string(&source).ok()?.into();
        let kind: String = env.get_string(&kind).ok()?.into();
        let request = Request::new(&url, &source, &kind, "GET").ok()?;
        let filter = FILTER.lock().ok()?;
        Some(filter.as_ref()?.check_network_request(&request).should_block() as jint)
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn applies_site_and_generic_selectors_exceptions_and_reviewed_scriptlets() {
        let engine = build("example.org##.banner\n##.global-ad\n##.excepted\nexample.org#@#.excepted\nexample.org##+js(json-prune, adSlots)\nexample.org##+js(unavailable, bad)".into());
        let rules = cosmetic_json(&engine, "https://example.org/", "global-ad\nexcepted");
        assert!(rules.contains(".banner") && rules.contains(".global-ad"));
        assert!(!rules.contains(".excepted") && !rules.contains("unavailable"));
        assert!(rules.contains("adSlots") && rules.contains("function shsPrune"));
        assert!(!cosmetic_json(&engine, "https://example.net/", "").contains("adSlots"));
    }

    #[test]
    fn matches_script_and_respects_exceptions() {
        let engine = build("||ads.example.com^$script\n@@||ads.example.com/news.js$script".into());
        let blocked = |file: &str, kind: &str| {
            let url = format!("https://ads.example.com/{file}");
            let req = Request::new(&url, "https://example.org/", kind, "GET").unwrap();
            engine.check_network_request(&req).should_block()
        };
        assert!(blocked("ad.js", "script"));
        assert!(!blocked("news.js", "script"));
        assert!(!blocked("photo.png", "image"));
    }
}
