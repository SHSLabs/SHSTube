use adblock::lists::{FilterSet, ParseOptions, RuleTypes};
use adblock::request::Request;
use adblock::Engine;
use jni::objects::{JObject, JString};
use jni::sys::jint;
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::Mutex;

// Android owns one browser filter repository for the process. Build the replacement
// outside the lock; no native pointers or lifetimes are exposed to the WebView.
static FILTER: Mutex<Option<Engine>> = Mutex::new(None);

fn build(text: String) -> Engine {
    let mut filters = FilterSet::new(false);
    let mut opts = ParseOptions::default();
    opts.rule_types = RuleTypes::NetworkOnly;
    filters.add_filter_list(text, opts);
    Engine::new_with_filter_set(filters)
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
