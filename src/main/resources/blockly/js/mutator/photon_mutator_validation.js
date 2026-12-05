(function () {
    "use strict";

    const PM = (window.PhotonMutator = window.PhotonMutator || {});

    const pending = new Map();
    let timer = null;

    function isMissing(block, slot) {
        const input = block.getInput(slot.name);
        if (!input)
            return false;
        return slot.kind === "field"
            ? !!slot.required && !block.getFieldValue(slot.name)
            : !!(input.connection && !input.connection.targetBlock());
    }

    function syncStatusField(block, ctx, missingValue, group) {
        const base = ctx.config.statusField;
        const field = base && block.getField(base + "0");
        const wanted = missingValue ? "" : "ok";
        if (field && field.getValue() !== wanted)
            PM.core.withoutUndo(() => field.setValue(wanted), group);
    }

    function validateBlock(block, ctx, group) {
        if (PM.core.isDead(block) || block.isInsertionMarker())
            return;

        PM.inputs.ensureStatusInput(block, ctx);

        const slots = [];
        (block.enabledFeatures_ || []).forEach((key) => {
            if (ctx.byKey[key])
                slots.push(...ctx.byKey[key].slots);
        });
        const missing = slots.filter((slot) => isMissing(block, slot));
        const labels = missing.map((slot) => slot.labelKey ? String(PM.core.t(slot.labelKey)).replace(/[\s:]+$/, "") : slot.name);

        block.setWarningText(labels.length
            ? PM.core.t(ctx.config.missingValueKey) + "\n" + labels.map((label) => "\u2022 " + label).join("\n")
            : null);
        syncStatusField(block, ctx, missing.some((slot) => slot.kind !== "field"), group);
    }

    function flush() {
        timer = null;
        const batch = Array.from(pending);
        pending.clear();
        batch.forEach(([block, group]) => {
            try {
                validateBlock(block, block.photonMutatorCtx_, group);
            } catch (err) {
                console.warn("[Photon] validation failed", err);
            }
        });
    }

    function queue(block, group) {
        pending.set(block, group);
        if (timer === null)
            timer = setTimeout(flush, 0);
    }

    function watch(workspace) {
        if (workspace.photonMutatorWatched_)
            return;
        workspace.photonMutatorWatched_ = true;
        workspace.addChangeListener((event) => {
            if (event.isUiEvent)
                return;
            [event.blockId, event.oldParentId, event.newParentId].forEach((id) => {
                const block = id && workspace.getBlockById(id);
                if (block && block.photonMutatorCtx_)
                    queue(block, event.group);
            });
        });
    }

    function install(block, ctx) {
        if (block.isInFlyout)
            return;
        block.photonMutatorCtx_ = ctx;
        watch(block.workspace);
        queue(block);
    }

    PM.validation = Object.freeze({install});

    if (PM.boot) PM.boot();
})();