(function () {
    function currentWorkspace() {
        return typeof workspace !== "undefined" ? workspace : Blockly.getMainWorkspace();
    }

    function withoutUndo(action) {
        var events = Blockly.Events;
        var previous = events.getRecordUndo ? events.getRecordUndo() : events.recordUndo;
        var setUndo = function (value) {
            if (events.setRecordUndo) events.setRecordUndo(value);
            else events.recordUndo = value;
        };
        setUndo(false);
        try {
            action();
        } finally {
            setUndo(previous !== false);
        }
    }

    window.PhotonFxRename = function (renames, typePattern, namePattern) {
        var types = new RegExp("^" + typePattern + "$");
        var names = new RegExp("^" + namePattern + "$");
        var mutatorInputs = window.PhotonMutator && window.PhotonMutator.inputs;
        withoutUndo(function () {
            currentWorkspace().getAllBlocks(false).forEach(function (block) {
                if (!types.test(block.type)) return;
                block.inputList.forEach(function (input) {
                    input.fieldRow.forEach(function (field) {
                        if (!names.test(field.name || "")) return;
                        var current = field.getValue();
                        if (!Object.prototype.hasOwnProperty.call(renames, current)) return;
                        var target = renames[current];
                        if (field.setReadableNameHint) field.setReadableNameHint(target[1]);
                        field.setValue(target[0]);
                    });
                });
                if (mutatorInputs && mutatorInputs.renameRemembered) mutatorInputs.renameRemembered(block, renames);
            });
        });
    };
})();
