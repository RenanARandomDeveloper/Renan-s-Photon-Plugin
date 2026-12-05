(function () {
    "use strict";

    const PM = (window.PhotonMutator = window.PhotonMutator || {});

    const REQUIRED_MODULES = ["core", "config", "inputs", "compose", "validation"];
    const MISSING_MODULES_CHECK_MS = 3000;

    const registered = new Set();
    let booted = false;

    const missingModules = () => REQUIRED_MODULES.filter((name) => !PM[name]);
    const label = (key) => String(PM.core.t(key)).replace(/%/g, "%%");

    function defineBlock(type, build) {
        Blockly.Blocks[type] = {
            init: function () {
                this.jsonInit(Object.assign({type}, build()));
            }
        };
    }

    function register(rawConfig) {
        try {
            const config = PM.config.normalize(rawConfig);
            if (registered.has(config.mutatorName)) {
                console.warn("[Photon] mutator already registered, ignoring: " + config.mutatorName);
                return false;
            }

            const ctx = {config, byKey: Object.create(null), byBlockType: Object.create(null)};
            config.features.forEach((f) => {
                ctx.byKey[f.key] = f;
                ctx.byBlockType[f.blockType] = f.key;
            });

            defineBlock(config.containerType, () => ({
                message0: label(config.containerMessageKey),
                message1: "%1",
                args1: [{type: "input_statement", name: "STACK"}],
                colour: config.colour
            }));
            config.features.forEach((f) => defineBlock(f.blockType, () => ({
                message0: label(f.labelKey),
                previousStatement: null,
                nextStatement: null,
                colour: f.colour || config.colour
            })));

            const mixin = {
                mutationToDom() {
                    const container = Blockly.utils.xml.createElement("mutation");
                    container.setAttribute("features", (this.enabledFeatures_ || []).join(","));
                    return container;
                },
                domToMutation(xmlElement) {
                    const attr = xmlElement.getAttribute("features");
                    this.enabledFeatures_ = PM.inputs.sanitizeFeatures(attr ? attr.split(",") : [], ctx.byKey);
                    this.updateShape_(false);
                },
                saveExtraState() {
                    return {features: (this.enabledFeatures_ || []).slice()};
                },
                loadExtraState(state) {
                    this.enabledFeatures_ = PM.inputs.sanitizeFeatures(state && state.features, ctx.byKey);
                    this.updateShape_(false);
                },
                decompose(workspace) {
                    return PM.compose.decompose(this, workspace, ctx);
                },
                compose(containerBlock) {
                    PM.compose.schedule(this, containerBlock, ctx);
                },
                updateShape_(insertDefaults) {
                    PM.inputs.updateShape(this, ctx, insertDefaults);
                }
            };

            Blockly.Extensions.registerMutator(config.mutatorName, mixin, undefined, config.features.map((f) => f.blockType));
            Blockly.Extensions.register(config.validationExtensionName, function () {
                PM.validation.install(this, ctx);
            });

            registered.add(config.mutatorName);
            return true;
        } catch (err) {
            const name = rawConfig && (rawConfig.mutatorName || (rawConfig.action + "_" + rawConfig.target)) || "?";
            console.error("[Photon] failed to register mutator " + name, err);
            return false;
        }
    }

    function boot() {
        if (booted || missingModules().length)
            return;
        booted = true;

        window.PhotonMutatorCommon = Object.freeze({
            register,
            slots: PM.config.slots,
            normalize: PM.config.normalize
        });

        const pending = window.PhotonMutatorPendingConfigs;
        window.PhotonMutatorPendingConfigs = Object.freeze({push: register});
        if (Array.isArray(pending))
            pending.forEach((config) => register(config));
    }

    PM.boot = boot;
    boot();

    if (!booted)
        setTimeout(() => {
            if (!booted)
                console.error("[Photon] mutators not registered, missing modules: " + missingModules().join(", "));
        }, MISSING_MODULES_CHECK_MS);
})();