function shsPrune(paths, required, options) {
    // Literal object paths only. Skip unsupported conditions instead of widening a rule.
    if (!paths || options || !/^[\w. ]+$/.test(paths + (required || ''))) return;
    const own = (obj, key) => obj && typeof obj === 'object' && Object.prototype.hasOwnProperty.call(obj, key);
    function parent(obj, path) {
        const parts = path.split('.');
        const key = parts.pop();
        for (const part of parts) {
            if (!own(obj, part)) return null;
            obj = obj[part];
        }
        return own(obj, key) ? [obj, key] : null;
    }
    const targets = paths.split(/ +/);
    const guards = required ? required.split(/ +/) : [];
    const parse = JSON.parse;
    JSON.parse = function () {
        const value = parse.apply(this, arguments);
        if (value && typeof value === 'object' && guards.every(path => parent(value, path))) {
            for (const path of targets) {
                const hit = parent(value, path);
                if (hit) delete hit[0][hit[1]];
            }
        }
        return value;
    };
}
