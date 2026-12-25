import QtQuick 2.15
import "."

// Lets files be dropped on a folder's row.
DropArea {
    id: drop
    anchors.fill: parent
    enabled: file_folder && win.canCarry
    keys: ["text/uri-list"]
    onDropped: function(event) { win.drop(event, file_path) }

    Rectangle {
        anchors.fill: parent
        anchors.margins: 3 * Theme.dp
        radius: 16 * Theme.dp
        visible: drop.containsDrag
        color: "transparent"
        border.width: 2 * Theme.dp
        border.color: Theme.accent
    }
}
