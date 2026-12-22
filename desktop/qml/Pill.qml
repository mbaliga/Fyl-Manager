import QtQuick 2.15
import Fylz 1.0
import "."

// A button with words.
Rectangle {
    id: pill

    property string text
    property string glyph
    property bool primary: false
    property bool danger: false
    signal clicked()

    readonly property color ink: primary ? (danger ? Theme.ground : Theme.accentInk)
                                         : danger ? Theme.danger : Theme.ink

    implicitWidth: row.implicitWidth + 32 * Theme.dp
    implicitHeight: 40 * Theme.dp
    radius: height / 2
    color: primary ? (danger ? Theme.danger : Theme.accent)
         : area.pressed ? Theme.press : area.containsMouse ? Theme.hover : "transparent"
    opacity: !enabled ? 0.35 : primary && area.pressed ? 0.85 : 1
    border.width: activeFocus ? 2 * Theme.dp : 0
    border.color: primary ? Theme.ink : Theme.accent
    activeFocusOnTab: true
    Accessible.role: Accessible.Button
    Accessible.name: text
    Accessible.onPressAction: pill.clicked()
    Keys.onReturnPressed: pill.clicked()
    Keys.onSpacePressed: pill.clicked()

    Row {
        id: row
        anchors.centerIn: parent
        spacing: 8 * Theme.dp
        Glyph {
            visible: pill.glyph !== ""
            name: pill.glyph
            width: 18 * Theme.dp
            height: width
            color: pill.ink
            anchors.verticalCenter: parent.verticalCenter
        }
        Label {
            text: pill.text
            color: pill.ink
            font.weight: Font.Medium
            anchors.verticalCenter: parent.verticalCenter
        }
    }

    MouseArea {
        id: area
        anchors.fill: parent
        hoverEnabled: true
        onClicked: pill.clicked()
    }
}
