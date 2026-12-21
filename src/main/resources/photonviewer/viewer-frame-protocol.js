'use strict';

(() => {
    const decoder = new TextDecoder();

    // A frame is binary sections, then a JSON header and its length (u32, little endian). Offsets in the header count
    // from the start of the buffer.
    function parseFrame(buffer) {
        const headerBytes = new DataView(buffer).getUint32(buffer.byteLength - 4, true);
        const headerAt = buffer.byteLength - 4 - headerBytes;
        return {
            frame: JSON.parse(decoder.decode(new Uint8Array(buffer, headerAt, headerBytes))),
            binary: new Uint8Array(buffer, 0, headerAt)
        };
    }

    window.PhotonFrameProtocol = Object.freeze({parse: parseFrame});
})();
