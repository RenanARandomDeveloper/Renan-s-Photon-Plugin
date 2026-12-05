(function () {
    "use strict";

    const PM = (window.PhotonMutator = window.PhotonMutator || {});

    const DRAG_RETRY_MS = 50;

    function readStack(containerBlock, ctx, prune) {
        const features = [];
        let item = containerBlock.getInputTargetBlock("STACK");
        while (item) {
            const next = item.getNextBlock();
            const feature = !item.isInsertionMarker() && ctx.byBlockType[item.type];
            if (feature && !features.includes(feature))
                features.push(feature);
            else if (feature && prune)
                item.dispose(true);
            item = next;
        }
        return features;
    }

    function refreshFlyout(containerBlock, ctx) {
        try {
            const workspace = containerBlock.workspace;
            const flyout = workspace && workspace.getFlyout ? workspace.getFlyout() : null;
            if (!flyout)
                return;

            const used = readStack(containerBlock, ctx, false);
            const wanted = ctx.config.features.filter((f) => !used.includes(f.key)).map((f) => f.blockType);
            const shown = flyout.getWorkspace().getTopBlocks(false).map((block) => block.type);
            if (PM.core.sameList(shown, wanted))
                return;

            flyout.show(wanted.map((type) => {
                const element = Blockly.utils.xml.createElement("block");
                element.setAttribute("type", type);
                return element;
            }));
        } catch (err) {
            console.warn("[Photon] could not refresh mutator flyout", err);
        }
    }

    function disposeStrayBlocks(containerBlock) {
        containerBlock.workspace.getTopBlocks(false).forEach((block) => {
            if (block !== containerBlock && !block.isInsertionMarker())
                block.dispose(false);
        });
    }

    function applyFeatureChange(block, features) {
        const previous = block.enabledFeatures_ || [];
        if (PM.core.sameList(previous, features))
            return;

        PM.core.withEventGroup(() => {
            const oldState = JSON.stringify(block.saveExtraState());
            block.enabledFeatures_ = previous.filter((feature) => features.includes(feature));
            block.updateShape_(false);
            block.enabledFeatures_ = features;
            PM.core.fireMutationEvent(block, oldState, JSON.stringify(block.saveExtraState()));
            block.updateShape_(true);
        });
    }

    function schedule(block, containerBlock, ctx) {
        const apply = () => {
            block.photonMutatorComposeTimer_ = null;
            if (PM.core.isDead(containerBlock) || PM.core.isDead(block))
                return;

            const workspace = containerBlock.workspace;
            if (workspace && typeof workspace.isDragging === "function" && workspace.isDragging()) {
                block.photonMutatorComposeTimer_ = setTimeout(apply, DRAG_RETRY_MS);
                return;
            }

            try {
                applyFeatureChange(block, readStack(containerBlock, ctx, true));
            } catch (err) {
                console.error("[Photon] mutator compose failed (" + ctx.config.mutatorName + ")", err);
            }
            refreshFlyout(containerBlock, ctx);
        };

        clearTimeout(block.photonMutatorComposeTimer_);
        block.photonMutatorComposeTimer_ = setTimeout(apply, 0);
    }

    function decompose(block, workspace, ctx) {
        const containerBlock = workspace.newBlock(ctx.config.containerType);
        containerBlock.initSvg();
        let connection = containerBlock.getInput("STACK").connection;
        PM.inputs.sanitizeFeatures(block.enabledFeatures_, ctx.byKey).forEach((feature) => {
            const itemBlock = workspace.newBlock(ctx.byKey[feature].blockType);
            itemBlock.initSvg();
            connection.connect(itemBlock.previousConnection);
            connection = itemBlock.nextConnection;
        });
        refreshFlyout(containerBlock, ctx);

        const onChange = (event) => {
            if (PM.core.isDead(containerBlock))
                workspace.removeChangeListener(onChange);
            else if (event.type === Blockly.Events.BLOCK_DRAG && !event.isStart)
                disposeStrayBlocks(containerBlock);
        };
        workspace.addChangeListener(onChange);

        return containerBlock;
    }

    PM.compose = Object.freeze({schedule, decompose});

    if (PM.boot) PM.boot();
})();