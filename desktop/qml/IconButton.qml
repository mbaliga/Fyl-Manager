import QtQuick 2.15
import Fylz 1.0
import "."

// A round button with nothing but a glyph; `label` is what a screen reader and a tooltip say.
Item {
    id: button

    property alias glyph: glyph.name
    property string label
    property color color: Theme.ink
    property bool on: false
    property bool tipAbove: false
    signal clicked()

    width: 40 * Theme.dp
    height: 40 * Theme.dp
    opacity: enabled ? 1 : 0.3
    activeFocusOnTab: true
    Accessible.role: Accessible.Button
    Accessible.name: label
    Accessible.onPressAction: button.clicked()
    Keys.onReturnPressed: button.clicked()
    Keys.onSpacePressed: button.clicked()

    Rectangle {
        anchors.fill: parent
        radius: width / 2
        color: area.pressed ? Theme.press : area.containsMouse ? Theme.hover
             : button.on ? Theme.chosen : "transparent"
        border.width: button.activeFocus ? 2 * Theme.dp : 0
        border.color: Theme.accent
    }

    Glyph {
        id: glyph
        anchors.centerIn: parent
        width: 22 * Theme.dp
        height: width
        color: button.color
    }

    MouseArea {
        id: area
        anchors.fill: parent
        hoverEnabled: true
        onClicked: button.clicked()
    }

    Tip {
        text: button.label
        above: button.tipAbove
        shown: area.containsMouse && !area.pressed && button.label !== ""
    }
}
