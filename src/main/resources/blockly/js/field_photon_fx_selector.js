(function () {
    "use strict";

    if (window.FieldPhotonFXSelector)
        return;

    const translations = new Map();
    let bridgeWarned = false;

    const hasBridge = fn => typeof javabridge !== 'undefined' && !!javabridge && typeof javabridge[fn] === 'function';
    function hostText(key) {
        if (typeof blockly_lang !== 'undefined' && blockly_lang && Object.prototype.hasOwnProperty.call(blockly_lang, key))
            return blockly_lang[key];
        return hasBridge('t') && typeof javabridge.photonNoSuchMethod_ !== 'function' ? javabridge.t(key) : null;
    }

    function t(key, fallback) {
        if (!translations.has(key)) {
            try {
                const text = hostText(key);
                if (typeof text === 'string' && text)
                    translations.set(key, text);
            } catch (err) {
                if (!bridgeWarned)
                    console.warn('[Photon] javabridge.t failed for ' + key, err);
                bridgeWarned = true;
            }
        }
        return translations.get(key) || fallback;
    }

    class FieldPhotonFXSelector extends Blockly.Field {
        constructor(validator, config) {
            super(Blockly.Field.SKIP_SETUP);

            this.SERIALIZABLE = true;
            this.CURSOR = 'pointer';
            this.maxDisplayLength = FieldPhotonFXSelector.MAX_DISPLAY_LENGTH;
            this.lastClickTime = 0;
            this.readableName = this.cachedReadableName = null;
            this.knownNames_ = new Map();

            if (config) this.configure_(config);
            this.setValue(config && config.value != null ? config.value : '');
            if (validator) this.setValidator(validator);
            this.setTooltip(() => this.getTooltipText());
        }

        static getDefaultText() {
            return t('blockly.extension.data_list_selector.no_entry', 'None');
        }

        static fromJson(options) {
            return new this(undefined, options);
        }

        static isPhotonFxAvailable_() {
            return typeof photon_fx !== 'undefined' && !!photon_fx
                && typeof photon_fx.openDataListEntrySelector === 'function';
        }

        getReadableName() {
            return this.readableName;
        }

        setReadableNameHint(name) {
            this.cachedReadableName = String(name || '').trim() || null;
        }

        getTooltipText() {
            const value = this.getValue();
            return value ? (this.readableName || value)
                : t('blockly.field_data_list_selector.tooltip.empty', 'No entry selected');
        }

        getText_() {
            const arrow = FieldPhotonFXSelector.DROPDOWN_ARROW;
            const room = FieldPhotonFXSelector.MAX_DISPLAY_LENGTH - arrow.length;
            const text = this.readableName || FieldPhotonFXSelector.getDefaultText();
            return (text.length > room ? text.substring(0, room - 3) + '...' : text) + arrow;
        }

        doClassValidation_(newValue) {
            return newValue == null ? null : String(newValue);
        }

        doValueUpdate_(newValue) {
            if (newValue !== this.value_ || this.cachedReadableName)
                this.updateReadableName_(newValue);
            super.doValueUpdate_(newValue);
        }

        updateReadableName_(value) {
            const hint = this.cachedReadableName;
            this.cachedReadableName = null;
            if (hint && value)
                this.knownNames_.set(value, hint);
            this.readableName = hint || (value ? this.knownNames_.get(value) || value : null);
        }

        showEditor_(e) {
            const now = Date.now();
            const isDoubleClick = now - this.lastClickTime < FieldPhotonFXSelector.DOUBLE_CLICK_TIME_MS;
            this.lastClickTime = isDoubleClick ? 0 : now;
            if (!isDoubleClick)
                return;
            if (e) e.stopPropagation();

            if (!FieldPhotonFXSelector.isPhotonFxAvailable_())
                return this.logMissingPhotonFx_();

            try {
                photon_fx.openDataListEntrySelector({
                    callback: (value, readableName) => this.handleEntrySelected_(value, readableName)
                });
            } catch (err) {
                console.error('[Photon] error opening entry selector: ' + err);
            }
        }

        handleEntrySelected_(value, readableName) {
            const safeValue = value == null ? '' : String(value).trim();
            this.setReadableNameHint(readableName || safeValue);

            const previousGroup = Blockly.Events.getGroup();
            Blockly.Events.setGroup(true);
            try {
                this.setValue(safeValue);
            } finally {
                this.cachedReadableName = null;
                Blockly.Events.setGroup(previousGroup);
                if (hasBridge('triggerEvent'))
                    javabridge.triggerEvent();
            }
        }

        logMissingPhotonFx_() {
            if (FieldPhotonFXSelector.missingLogged_)
                return;
            FieldPhotonFXSelector.missingLogged_ = true;

            let diag;
            try {
                diag = 'window===window.top: ' + (window === window.top)
                    + ' | window.top.photon_fx: ' + typeof window.top.photon_fx
                    + ' | window.parent.photon_fx: ' + typeof window.parent.photon_fx
                    + ' | href: ' + window.location.href;
            } catch (err) {
                diag = 'diagnostics unavailable: ' + err;
            }
            console.error('[Photon] photon_fx.openDataListEntrySelector not found | ' + diag);
        }

        toXml(element) {
            const value = this.getValue();
            element.textContent = value || '';
            if (value && this.readableName)
                element.setAttribute('readable_name', this.readableName);
            return element;
        }

        fromXml(element) {
            const name = (element.getAttribute('readable_name') || '').trim();
            if (name) this.cachedReadableName = name;
            try {
                this.setValue(element.textContent);
            } finally {
                this.cachedReadableName = null;
            }
        }

        dispose() {
            super.dispose();
            this.readableName = this.cachedReadableName = null;
            this.knownNames_.clear();
        }
    }

    FieldPhotonFXSelector.DROPDOWN_ARROW = ' \u25BE';
    FieldPhotonFXSelector.DOUBLE_CLICK_TIME_MS = 500;
    FieldPhotonFXSelector.MAX_DISPLAY_LENGTH = 75;
    FieldPhotonFXSelector.missingLogged_ = false;

    window.FieldPhotonFXSelector = FieldPhotonFXSelector;

    try {
        Blockly.fieldRegistry.register('field_photon_fx_selector', FieldPhotonFXSelector);
    } catch (err) {
        console.warn('[Photon] field_photon_fx_selector already registered, ignoring: ' + err);
    }
})();