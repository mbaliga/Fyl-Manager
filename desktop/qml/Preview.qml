import QtQuick 2.15
import Fylz 1.0
import "."

// A look at one file without leaving the folder. Pictures, text, PDF pages, sound and video are
// shown here; anything else says what it is and offers the system's app for it.
Item {
    id: preview

    property var item: ({})
    property string kind
    property string label
    property bool shown: false
    property bool noPlayer: false
    property var siblings: [] // paths beside this one, for the arrows

    anchors.fill: parent
    visible: opacity > 0
    opacity: shown ? 1 : 0
    z: 30
    Behavior on opacity { NumberAnimation { duration: Theme.quick } }

    readonly property int place: siblings.indexOf(item.path)

    // `file` is an item as the rows hold it; its kind is looked up from its content.
    function open(file, beside) {
        siblings = beside || []
        show(file)
        shown = true
        preview.forceActiveFocus()
    }
    function show(file) {
        kind = ""
        label = ""
        item = file
        fylz.call({ op: "describe", path: file.path }, function(answer) {
            if (preview.item.path !== file.path)
                return
            if (answer.error) {
                preview.kind = "none"
                preview.label = win.words(answer.error)
                return
            }
            preview.item = answer.ok
            preview.label = answer.ok.label || ""
            preview.kind = answer.ok.class
        })
    }
    function step(by) {
        var next = place + by
        if (place < 0 || next < 0 || next >= siblings.length)
            return
        fylz.call({ op: "describe", path: siblings[next] }, function(answer) {
            if (answer.ok)
                preview.show(answer.ok)
        })
    }
    function close() {
        shown = false
        kind = "" // stops a film that is playing
        win.focusRows()
    }

    Keys.onEscapePressed: close()
    Keys.onBackPressed: close()
    Keys.onSpacePressed: close()
    Keys.onLeftPressed: step(-1)
    Keys.onRightPressed: step(1)

    Rectangle {
        anchors.fill: parent
        color: Theme.ground
        MouseArea { anchors.fill: parent; hoverEnabled: true; acceptedButtons: Qt.AllButtons }
    }

    Item {
        id: bar
        width: parent.width
        height: 72 * Theme.dp
        z: 2
        IconButton {
            id: leave
            x: 12 * Theme.dp
            y: 16 * Theme.dp
            glyph: "back"
            label: qsTr("Close")
            onClicked: preview.close()
        }
        Column {
            anchors.left: leave.right
            anchors.leftMargin: 8 * Theme.dp
            anchors.right: actions.left
            anchors.rightMargin: 12 * Theme.dp
            anchors.verticalCenter: leave.verticalCenter
            Label {
                width: parent.width
                text: preview.item.name || ""
                font.weight: Font.DemiBold
                font.pixelSize: Math.round(16 * Theme.dp)
                elide: Text.ElideMiddle
            }
            Label {
                width: parent.width
                color: Theme.quiet
                font.pixelSize: Theme.small
                text: {
                    var parts = [fylz.size(preview.item.size || 0)]
                    if (preview.item.modified > 0)
                        parts.push(fylz.longDate(preview.item.modified))
                    return parts.join("  \u00b7  ")
                }
            }
        }
        Row {
            id: actions
            anchors.right: parent.right
            anchors.rightMargin: 12 * Theme.dp
            y: 16 * Theme.dp
            IconButton {
                visible: preview.siblings.length > 1 && preview.width > 480 * Theme.dp
                enabled: preview.place > 0
                glyph: "back"
                label: qsTr("Previous")
                onClicked: preview.step(-1)
            }
            IconButton {
                visible: preview.siblings.length > 1 && preview.width > 480 * Theme.dp
                enabled: preview.place >= 0 && preview.place < preview.siblings.length - 1
                glyph: "forward"
                label: qsTr("Next")
                onClicked: preview.step(1)
            }
            IconButton {
                glyph: "open"
                label: qsTr("Open in another app")
                onClicked: win.openOutside(preview.item.path)
            }
        }
    }

    Loader {
        id: stage
        anchors.top: bar.bottom
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.bottom: parent.bottom
        source: {
            switch (preview.kind) {
            case "": return ""
            case "image": return "PreviewPicture.qml"
            case "text": return "PreviewText.qml"
            case "pdf": return fylz.hasPdf ? "PreviewPdf.qml" : "PreviewNone.qml"
            case "audio":
            case "video": return preview.noPlayer ? "PreviewNone.qml" : "PreviewMedia" + fylz.qtMajor + ".qml"
            default: return "PreviewNone.qml"
            }
        }
        // Qt's multimedia part is optional on Linux: without it, a film opens in the system's player.
        onStatusChanged: if (status === Loader.Error) preview.noPlayer = true
    }
}
