'use strict';

(() => {
    const decoder = new TextDecoder();

    function parseFrame(buffer) {
        const jsonLength = new DataView(buffer).getUint32(0, true);
        const frame = JSON.parse(decoder.decode(new Uint8Array(buffer, 4, jsonLength)));
        const tintBytes = (jsonLength + 3 & ~3) + 4;
        const dataBytes = tintBytes + frame.tints * 1024;
        return {
            frame,
            tints: new Uint8Array(buffer, tintBytes, frame.tints * 1024),
            binary: new Uint8Array(buffer, dataBytes)
        };
    }


    window.PhotonFrameProtocol = Object.freeze({parse: parseFrame});
})();
