// Pass the existing UM5Tools instance and selected target Bus IDs.
function createFromSource(UM5Tools, sourceId, changeKind, targetObjectIds, onOk, onError, relationshipType) {
    if (!Array.isArray(targetObjectIds)) throw new TypeError("Expected targetObjectIds array");
    if ((targetObjectIds.length || relationshipType != null)
            && relationshipType !== "sdxECBSheetItem" && relationshipType !== "sdxECBSheetBOM") {
        throw new Error("Expected relationshipType sdxECBSheetItem or sdxECBSheetBOM");
    }
    const ids = Array.from(new Set(targetObjectIds.map(function (id) {
        if (typeof id !== "string" || !id.trim() || id.includes(",")) {
            throw new Error("Invalid target object ID");
        }
        return id.trim();
    })));

    return UM5Tools.WS.getJustData({
        data: {
            findProgram: "sdxEcCreateFromSource",
            findFunction: "createFromSource",
            findParams: "sourceId=" + encodeURIComponent(sourceId)
                + "&changeKind=" + encodeURIComponent(changeKind)
                + (relationshipType ? "&relationshipType=" + encodeURIComponent(relationshipType) : "")
                + "&targetObjectCount=" + ids.length
                + "&targetObjectIds=" + encodeURIComponent(ids.join(","))
        },
        methodType: "POST",
        timeout: 7200e3,
        forceReload: true,
        onOk: onOk,
        onError: onError
    });
}
