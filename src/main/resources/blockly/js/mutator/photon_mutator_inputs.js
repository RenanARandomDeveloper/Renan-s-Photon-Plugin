(function () {
    "use strict";

    const PM = (window.PhotonMutator = window.PhotonMutator || {});

    const memo = (block) => block.photonMutatorMemo_ || (block.photonMutatorMemo_ = {values: {}, hints: {}});
    const alignRight = () => Blockly.inputs && Blockly.inputs.Align ? Blockly.inputs.Align.RIGHT : Blockly.ALIGN_RIGHT;

    function connectDefaultBlock(input, workspace, spec, remembered) {
        if (!input.connection || input.connection.targetBlock())
            return;

        const value = remembered != null ? remembered : spec.value;
        let child = null;
        let announced = false;
        try {
            PM.core.silently(() => {
                child = workspace.newBlock(spec.blockType);
                child.setFieldValue(String(value), spec.field);
            });
            if (workspace.rendered)
                child.initSvg();
            PM.core.fireCreateEvent(child);
            announced = true;
            input.connection.connect(child.outputConnection);
            if (workspace.rendered)
                (child.queueRender || child.render).call(child);
        } catch (err) {
            console.warn("[Photon] could not attach default block " + spec.blockType, err);
            if (child && !PM.core.isDead(child))
                announced ? child.dispose(false) : PM.core.silently(() => child.dispose(false));
        }
    }

    function addFeatureInputs(block, feature, insertDefaults) {
        const saved = memo(block);

        feature.slots.forEach((slot) => {
            if (block.getInput(slot.name))
                return;

            const remembered = saved.values[slot.name];

            if (slot.kind === "field") {
                const field = Blockly.fieldRegistry.fromJson(slot.field);
                if (!field) {
                    console.warn("[Photon] could not create field for slot " + slot.name);
                    return;
                }
                const input = block.appendDummyInput(slot.name).setAlign(alignRight());
                if (slot.labelKey)
                    input.appendField(PM.core.t(slot.labelKey));
                input.appendField(field, slot.name);

                const initial = remembered != null ? remembered : (insertDefaults ? slot.default : undefined);
                if (initial == null)
                    return;
                const hint = saved.hints[slot.name];
                if (hint && typeof field.setReadableNameHint === "function")
                    field.setReadableNameHint(hint);
                const apply = () => block.setFieldValue(initial, slot.name);
                if (insertDefaults)
                    apply();
                else
                    PM.core.silently(apply);
            } else {
                const input = block.appendValueInput(slot.name).setCheck(slot.check).setAlign(alignRight());
                if (slot.labelKey)
                    input.appendField(PM.core.t(slot.labelKey));
                if (insertDefaults)
                    connectDefaultBlock(input, block.workspace, slot.default, remembered);
            }
        });
    }

    function removeFeatureInputs(block, feature) {
        const saved = memo(block);

        feature.slots.forEach((slot) => {
            const input = block.getInput(slot.name);
            if (!input)
                return;

            if (input.connection) {
                const child = input.connection.targetBlock();
                if (child && slot.default && child.type === slot.default.blockType) {
                    saved.values[slot.name] = child.getFieldValue(slot.default.field);
                    child.dispose(false);
                } else if (child) {
                    child.unplug(false);
                    if (child.bumpNeighbours)
                        child.bumpNeighbours();
                }
            } else {
                const field = block.getField(slot.name);
                if (field) {
                    saved.values[slot.name] = field.getValue();
                    if (typeof field.getReadableName === "function")
                        saved.hints[slot.name] = field.getReadableName();
                }
            }

            block.removeInput(slot.name);
        });
    }

    function renameRemembered(block, renames) {
        const saved = block.photonMutatorMemo_;
        if (!saved)
            return;
        Object.keys(saved.hints).forEach((slot) => {
            const current = saved.values[slot];
            if (!Object.prototype.hasOwnProperty.call(renames, current))
                return;
            saved.values[slot] = renames[current][0];
            saved.hints[slot] = renames[current][1];
        });
    }

    function sanitizeFeatures(list, byKey) {
        const result = [];
        (Array.isArray(list) ? list : []).forEach((raw) => {
            const key = String(raw).trim();
            if (!key || result.includes(key))
                return;
            if (byKey[key])
                result.push(key);
            else
                console.warn("[Photon] unknown mutator feature ignored: " + key);
        });
        return result;
    }

    function ensureStatusInput(block, ctx) {
        const name = ctx.config.statusField && ctx.config.statusField + "0";
        if (!name || block.getInput(name))
            return;
        const input = block.appendDummyInput(name);
        input.appendField(new Blockly.FieldLabelSerializable("ok"), name);
        input.setVisible(false);
    }

    function reorderInputs(block, enabled, ctx) {
        const wanted = [];
        enabled.forEach((key) => {
            if (ctx.byKey[key])
                ctx.byKey[key].slots.forEach((slot) => {
                    if (block.getInput(slot.name))
                        wanted.push(slot.name);
                });
        });
        if (!wanted.length)
            return;

        const anchor = ctx.config.insertBefore && block.getInput(ctx.config.insertBefore) ? ctx.config.insertBefore : null;
        const names = block.inputList.map((input) => input.name);
        const end = anchor ? names.indexOf(anchor) : names.length;
        if (PM.core.sameList(names.slice(Math.max(0, end - wanted.length), end), wanted))
            return;

        wanted.forEach((name) => block.moveInputBefore(name, anchor));
    }

    function updateShape(block, ctx, insertDefaults) {
        const enabled = block.enabledFeatures_ || [];

        PM.core.withEventGroup(() => {
            ensureStatusInput(block, ctx);

            ctx.config.features.forEach((feature) => {
                if (!enabled.includes(feature.key))
                    removeFeatureInputs(block, feature);
            });
            enabled.forEach((key) => {
                if (ctx.byKey[key])
                    addFeatureInputs(block, ctx.byKey[key], insertDefaults);
            });

            reorderInputs(block, enabled, ctx);
        });
    }

    PM.inputs = Object.freeze({sanitizeFeatures, updateShape, ensureStatusInput, renameRemembered});

    if (PM.boot) PM.boot();
})();