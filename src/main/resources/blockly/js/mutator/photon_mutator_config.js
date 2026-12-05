(function () {
    "use strict";

    const PM = (window.PhotonMutator = window.PhotonMutator || {});

    const valueSlot = (name, labelKey, check, blockType, field, value) =>
        ({name, kind: "value", labelKey, check, default: {blockType, field, value}});

    const Slots = Object.freeze({
        value: valueSlot,

        name: (slotName, labelKey) => ({
            name: slotName || "Name0",
            kind: "field",
            labelKey: labelKey || PM.core.KEY + "name",
            required: true,
            field: {type: "field_photon_fx_selector"}
        }),

        vector3: (namePrefix, labelPrefix, defaultValue) => ["X", "Y", "Z"].map((axis) =>
            valueSlot(namePrefix + axis + "0", labelPrefix + axis.toLowerCase(), "Number", "math_number", "NUM", defaultValue)),

        dropdown: (name, labelKey, options, defaultValue) =>
            ({name, kind: "field", labelKey, default: defaultValue, field: {type: "field_dropdown", options}})
    });

    function featureLibrary() {
        const KEY = PM.core.KEY;
        const flag = (slot, key) => () => [valueSlot(slot, KEY + key, "Boolean", "logic_boolean", "BOOL", "FALSE")];
        const vec3 = (prefix, key, value) => () => Slots.vector3(prefix, KEY + key, value);
        const autorotateModes = () => ["none", "forward", "look", "xrot"]
            .map((mode) => [PM.core.t(KEY + "autorotate." + mode), mode.toUpperCase()]);

        return {
            name: () => [Slots.name()],
            offset: vec3("OffSet", "offset", "0"),
            rotation: vec3("Rotation", "rotation", "0"),
            scale: vec3("Scale", "scale", "1"),
            delay: () => [valueSlot("Delay0", KEY + "delay", "Number", "math_number", "NUM", "0")],
            force: flag("Force0", "force"),
            forcedeath: flag("Death0", "forcedeath"),
            allowmulti: flag("Multi0", "allowmulti"),
            state: flag("State0", "state"),
            autorotate: () => [Slots.dropdown("Auto0", KEY + "autorotate", autorotateModes, "NONE")]
        };
    }

    function normalizeConfig(raw) {
        if (!raw || !Array.isArray(raw.features) || !raw.features.length)
            throw new Error("mutator config without features");

        const KEY = PM.core.KEY;
        const library = featureLibrary();
        const cfg = Object.assign({}, raw);
        const family = (cfg.action && cfg.target) ? cfg.action + "_" + cfg.target : null;

        if (family) {
            cfg.containerType = cfg.containerType || family + "_mutator_container";
            cfg.mutatorName = cfg.mutatorName || family + "_mutator";
            cfg.validationExtensionName = cfg.validationExtensionName || family + "_validate_inputs";
        }
        cfg.statusField = cfg.statusField === undefined ? "RequiredValues" : cfg.statusField;
        cfg.containerMessageKey = cfg.containerMessageKey || KEY + "container";
        cfg.missingValueKey = cfg.missingValueKey || KEY + "missing_value";

        if (!cfg.containerType || !cfg.mutatorName || !cfg.validationExtensionName)
            throw new Error("mutator config needs action+target or explicit containerType/mutatorName/validationExtensionName");

        const fail = (message) => {
            throw new Error(message + " in " + cfg.mutatorName);
        };
        const seenKeys = new Set();
        const seenSlots = new Set();
        cfg.features = cfg.features.map((entry) => {
            const f = (typeof entry === "string") ? {key: entry} : Object.assign({}, entry);
            if (!f.key)
                fail("mutator feature without key");
            if (seenKeys.has(f.key))
                fail("duplicate mutator feature '" + f.key + "'");
            seenKeys.add(f.key);

            f.blockType = f.blockType || (family ? family + "_mutator_" + f.key : null);
            if (!f.blockType)
                fail("feature '" + f.key + "' without blockType");
            f.labelKey = f.labelKey || KEY + f.key;

            if (typeof f.slots === "function")
                f.slots = f.slots();
            if (!f.slots) {
                if (!Object.prototype.hasOwnProperty.call(library, f.key))
                    fail("unknown mutator feature '" + f.key + "'");
                f.slots = library[f.key]();
            }

            f.slots.forEach((slot) => {
                if (seenSlots.has(slot.name))
                    fail("duplicate slot '" + slot.name + "'");
                seenSlots.add(slot.name);
            });
            return f;
        });

        return cfg;
    }

    PM.config = Object.freeze({slots: Slots, normalize: normalizeConfig});

    if (PM.boot) PM.boot();
})();