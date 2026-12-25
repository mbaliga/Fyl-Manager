import QtQuick 2.15
import "."

Item {
    Column {
        anchors.centerIn: parent
        anchors.verticalCenterOffset: -40 * Theme.dp
        spacing: 14 * Theme.dp
        FileIcon {
            anchors.horizontalCenter: parent.horizontalCenter
            width: 84 * Theme.dp
            height: width
            kind: preview.kind
            picture: false
        }
        Label {
            anchors.horizontalCenter: parent.horizontalCenter
            text: preview.label !== "" ? preview.label : qsTr("No preview for this kind of file")
            color: Theme.quiet
        }
        Pill {
            anchors.horizontalCenter: parent.horizontalCenter
            text: qsTr("Open in another app")
            glyph: "open"
            primary: true
            visible: preview.kind !== "none"
            onClicked: win.openOutside(preview.item.path)
        }
    }
}
