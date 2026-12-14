// Pass the existing UM5Tools instance and selected relationship IDs, not object IDs.
function createFromSource(UM5Tools, sourceId, changeKind, connectionIds, onOk, onError, relationshipType) {
    if (!Array.isArray(connectionIds)) throw new TypeError("Expected connectionIds array");
    if ((connectionIds.length || relationshipType != null)
            && relationshipType !== "sdxECBSheetItem" && relationshipType !== "sdxECBSheetBOM") {
        throw new Error("Expected relationshipType sdxECBSheetItem or sdxECBSheetBOM");
    }
    const ids = connectionIds.map(function (id) {
        if (typeof id !== "string" || !id.trim() || id.includes(",")) {
            throw new Error("Invalid connection ID");
        }
        return id.trim();
    });
    if (new Set(ids).size !== ids.length) throw new Error("Duplicate connection ID");

    return UM5Tools.WS.getJustData({
        data: {
            findProgram: "sdxEcCreateFromSource",
            findFunction: "createFromSource",
            findParams: "sourceId=" + encodeURIComponent(sourceId)
                + "&changeKind=" + encodeURIComponent(changeKind)
                + (relationshipType ? "&relationshipType=" + encodeURIComponent(relationshipType) : "")
                + "&connectionCount=" + ids.length
                + "&connectionIds=" + encodeURIComponent(ids.join(","))
        },
        methodType: "POST",
        timeout: 7200e3,
        forceReload: true,
        onOk: onOk,
        onError: onError
    });
}
