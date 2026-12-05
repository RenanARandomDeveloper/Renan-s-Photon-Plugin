(function () {
    "use strict";

    const PM = (window.PhotonMutator = window.PhotonMutator || {});

    const KEY = "blockly.block.photon_mutator.";
    const MISSING_TEXT = "\u26A0 text not loaded";
    const MIN_DISPLAY_LENGTH = 100;
    const SEARCH_INTERVAL_MS = 1000;
    const MAX_SEARCH_GAP_MS = 60000;
    const SCAN_DEPTH = 2;
    const SCAN_MIN_KEYS = 20;
    const SKIP_GLOBALS = new Set(["window", "self", "top", "parent", "frames", "document", "location", "navigator",
        "history", "performance", "screen", "localStorage", "sessionStorage", "indexedDB", "caches",
        "customElements", "crypto", "chrome", "external", "Blockly"]);
    const HOST_REF = /([A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)*)\s*([(\[])\s*(['"`])(blockly\.[\w.]+)\3/g;

    (function patchFieldDisplayLength() {
        try {
            const proto = typeof Blockly !== "undefined" && Blockly.Field && Blockly.Field.prototype;
            if (!proto || proto.photonDisplayLengthPatched_ || typeof proto.getDisplayText_ !== "function")
                return;
            const original = proto.getDisplayText_;
            proto.getDisplayText_ = function () {
                const previous = this.maxDisplayLength;
                if (!(previous >= MIN_DISPLAY_LENGTH))
                    this.maxDisplayLength = MIN_DISPLAY_LENGTH;
                try {
                    return original.apply(this, arguments);
                } finally {
                    this.maxDisplayLength = previous;
                }
            };
            proto.photonDisplayLengthPatched_ = true;
        } catch (err) {
            console.warn("[Photon] could not raise Blockly maxDisplayLength", err);
        }
    })();

    const translations = new Map();
    let resolver = null;
    let lastSearch = 0;
    let searchGap = SEARCH_INTERVAL_MS;
    let warned = false;

    const attempt = (fn) => {
        try {
            return fn();
        } catch (err) {
            return undefined;
        }
    };
    const read = (store, key) => store instanceof Map ? store.get(key) : store[key];
    const evalPath = (path) => attempt(() => new Function("return " + path)());

    function hostResolver(path, isCall) {
        const dot = path.lastIndexOf(".");
        const owner = dot < 0 ? undefined : evalPath(path.slice(0, dot));
        const target = dot < 0 ? evalPath(path) : owner && owner[path.slice(dot + 1)];
        if (isCall)
            return typeof target === "function" && {path: path + "(key)", get: (key) => target.call(owner, key)};
        return target && typeof target === "object" && {path: path + "[key]", get: (key) => read(target, key)};
    }

    function scan(obj, depth, seen) {
        if (!obj || typeof obj !== "object" || obj.nodeType || seen.has(obj))
            return null;
        seen.add(obj);

        const keys = attempt(() => obj instanceof Map ? Array.from(obj.keys()) : Object.keys(obj)) || [];
        if (keys.filter((k) => String(k).startsWith("blockly.")).length >= SCAN_MIN_KEYS)
            return obj;

        const names = depth > 0 ? attempt(() => Object.getOwnPropertyNames(obj)) || [] : [];
        for (const name of names) {
            const found = !SKIP_GLOBALS.has(name) && scan(attempt(() => obj[name]), depth - 1, seen);
            if (found)
                return found;
        }
        return null;
    }

    function findResolver() {
        const registry = Blockly.registry;
        const fields = registry.getAllItems(registry.Type.FIELD) || {};
        for (const name in fields) {
            if (typeof fields[name] !== "function" || name.includes("photon"))
                continue;
            const source = Function.prototype.toString.call(fields[name]);
            let ref;
            HOST_REF.lastIndex = 0;
            while ((ref = HOST_REF.exec(source))) {
                if (/^(?:this|console)\b/.test(ref[1]))
                    continue;
                const candidate = hostResolver(ref[1], ref[2] === "(");
                const sample = candidate && attempt(() => candidate.get(ref[4]));
                if (typeof sample === "string" && sample && sample !== ref[4])
                    return candidate;
            }
        }
        const store = scan(window, SCAN_DEPTH, new Set());
        return store && {path: "global store", get: (key) => read(store, key)};
    }

    function hostText(key) {
        if (typeof blockly_lang !== "undefined" && blockly_lang && Object.prototype.hasOwnProperty.call(blockly_lang, key))
            return blockly_lang[key];
        const bridge = typeof javabridge !== "undefined" ? javabridge : null;
        return bridge && typeof bridge.t === "function" && typeof bridge.photonNoSuchMethod_ !== "function" ? bridge.t(key) : null;
    }

    function t(key) {
        const cached = translations.get(key);
        if (cached)
            return cached;

        let text = attempt(() => hostText(key));
        if (!text || text === key) {
            const now = Date.now();
            if (!resolver && now - lastSearch >= searchGap) {
                lastSearch = now;
                resolver = attempt(findResolver) || null;
                if (resolver)
                    console.info("[Photon] translations resolved through " + resolver.path);
                else
                    searchGap = Math.min(searchGap * 2, MAX_SEARCH_GAP_MS);
            }
            text = resolver && attempt(() => resolver.get(key));
        }
        if (typeof text === "string" && text && text !== key) {
            translations.set(key, text);
            return text;
        }

        if (!warned) {
            warned = true;
            console.warn("[Photon] no translation for " + key + " (resolver: " + (resolver ? resolver.path : "none") + ")");
        }
        return MISSING_TEXT;
    }

    const isDead = (block) => !block || !!block.disposed || (typeof block.isDeadOrDying === "function" && block.isDeadOrDying());

    const sameList = (a, b) => a.length === b.length && a.every((item, i) => item === b[i]);

    function around(before, after, fn) {
        before();
        try {
            return fn();
        } finally {
            after();
        }
    }

    function withEventGroup(fn) {
        const events = Blockly.Events;
        return events.getGroup() ? fn() : around(() => events.setGroup(true), () => events.setGroup(false), fn);
    }

    const silently = (fn) => around(() => Blockly.Events.disable(), () => Blockly.Events.enable(), fn);

    function withoutUndo(fn, group) {
        const events = Blockly.Events;
        if (typeof events.setRecordUndo === "function" && typeof events.getRecordUndo === "function") {
            const recording = events.getRecordUndo();
            return around(() => events.setRecordUndo(false), () => events.setRecordUndo(recording), fn);
        }
        const previousGroup = events.getGroup();
        return around(() => group && events.setGroup(group), () => events.setGroup(previousGroup), fn);
    }

    function fire(type, fallbackClass, args) {
        const events = Blockly.Events;
        if (!events.isEnabled())
            return;
        try {
            const EventClass = (typeof events.get === "function" && events.get(type)) || events[fallbackClass];
            events.fire(new EventClass(...args));
        } catch (err) {
            console.warn("[Photon] could not fire " + type + " event", err);
        }
    }

    PM.core = Object.freeze({
        KEY, t, isDead, withEventGroup, silently, withoutUndo, sameList,
        fireMutationEvent: (block, oldState, newState) => {
            if (oldState !== newState)
                fire(Blockly.Events.BLOCK_CHANGE, "BlockChange", [block, "mutation", null, oldState, newState]);
        },
        fireCreateEvent: (block) => fire(Blockly.Events.BLOCK_CREATE, "BlockCreate", [block])
    });

    if (PM.boot) PM.boot();
})();