import QtQuick 2.15
import Fylz 1.0
import "."

// A folder, a picture's own thumbnail, or a line glyph for the kind of file.
Item {
    id: icon

    property string kind
    property string path
    property real modified: 0
    property bool picture: true
    property bool broken: false

    readonly property bool wantsPicture: picture && kind === "image"

    Glyph {
        anchors.fill: parent
        visible: thumbnail.status !== Image.Ready
        name: icon.broken ? "link" : icon.kind === "folder" || icon.kind === "app" || icon.kind === "font"
              || icon.kind === "image" || icon.kind === "video" || icon.kind === "audio"
              || icon.kind === "archive" || icon.kind === "text" || icon.kind === "pdf"
              || icon.kind === "document" ? icon.kind : "other"
        color: icon.kind === "folder" ? Theme.folder : Theme.quiet
        weight: icon.width > 36 * Theme.dp ? 0.9 : 1.4
    }

    Image {
        id: thumbnail
        anchors.fill: parent
        asynchronous: true
        fillMode: Image.PreserveAspectFit
        sourceSize.width: Math.ceil(width * 2)
        sourceSize.height: Math.ceil(height * 2)
        source: icon.wantsPicture && icon.path !== "" ? fylz.thumbnail(icon.path, icon.modified) : ""
    }
}
