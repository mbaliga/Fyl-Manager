import QtQuick 2.15
import "."

// The name of a glyph, after the pointer has rested on it.
Rectangle {
    id: tip

    property alias text: label.text
    property bool shown: false

    visible: opacity > 0
    opacity: 0
    z: 100
    anchors.top: parent.bottom
    anchors.topMargin: 4 * Theme.dp
    x: Math.min(0, 0) + (parent.width - width) / 2
    width: label.implicitWidth + 18 * Theme.dp
    height: label.implicitHeight + 10 * Theme.dp
    radius: height / 2
    color: Theme.ink

    Label {
        id: label
        anchors.centerIn: parent
        color: Theme.ground
        font.pixelSize: Theme.small
    }

    states: State {
        name: "shown"
        when: tip.shown
        PropertyChanges { target: tip; opacity: 1 }
    }
    transitions: Transition {
        to: "shown"
        SequentialAnimation {
            PauseAnimation { duration: 700 }
            NumberAnimation { property: "opacity"; duration: Theme.quick }
        }
    }
}
