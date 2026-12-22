import QtQuick 2.15
import "."

// A question in front of everything: a card in the middle of a wide window, at the foot of a
// narrow one. `open()` shows it, Escape and a tap beside it close it.
Item {
    id: sheet

    property string title
    property string detail
    property bool shown: false
    default property alias content: body.data
    property alias buttons: buttons.data
    signal closed()

    anchors.fill: parent
    visible: scrim.opacity > 0
    z: 50

    function open() {
        shown = true
        sheet.forceActiveFocus()
    }
    function close() {
        if (!shown)
            return
        shown = false
        closed()
        win.focusRows()
    }

    Keys.onEscapePressed: sheet.close()
    Keys.onBackPressed: sheet.close()

    Rectangle {
        id: scrim
        anchors.fill: parent
        color: Theme.scrim
        opacity: sheet.shown ? 1 : 0
        Behavior on opacity { NumberAnimation { duration: Theme.quick } }
        MouseArea {
            anchors.fill: parent
            hoverEnabled: true
            acceptedButtons: Qt.AllButtons
            onClicked: sheet.close()
            onWheel: function(wheel) { wheel.accepted = true }
        }
    }

    Rectangle {
        id: card
        readonly property bool foot: !win.wide
        width: foot ? parent.width - 24 * Theme.dp : Math.min(parent.width - 48 * Theme.dp, 420 * Theme.dp)
        height: column.height + 48 * Theme.dp
        anchors.horizontalCenter: parent.horizontalCenter
        y: (foot ? parent.height - height - 12 * Theme.dp - win.keyboard
                 : Math.max(24 * Theme.dp, (parent.height - win.keyboard - height) * 0.42))
           + (sheet.shown ? 0 : 16 * Theme.dp)
        opacity: scrim.opacity
        radius: 28 * Theme.dp
        color: Theme.raised
        Behavior on y { NumberAnimation { duration: Theme.calm; easing.type: Easing.OutCubic } }

        MouseArea { anchors.fill: parent; hoverEnabled: true } // the card itself is not beside it

        Column {
            id: column
            x: 24 * Theme.dp
            y: 24 * Theme.dp
            width: parent.width - 48 * Theme.dp
            spacing: 16 * Theme.dp

            Label {
                width: parent.width
                text: sheet.title
                font.pixelSize: Math.round(19 * Theme.dp)
                font.weight: Font.DemiBold
                wrapMode: Text.Wrap
                maximumLineCount: 3
            }
            Label {
                width: parent.width
                visible: text !== ""
                text: sheet.detail
                color: Theme.quiet
                wrapMode: Text.Wrap
                lineHeight: 1.25
                maximumLineCount: 6
            }

            Column {
                id: body
                width: parent.width
                spacing: 12 * Theme.dp
                visible: children.length > 0
            }
            Row {
                id: buttons
                anchors.right: parent.right
                spacing: 6 * Theme.dp
            }
        }
    }
}
