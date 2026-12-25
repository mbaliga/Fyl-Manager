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
    property bool above: false
    y: above ? -height - 8 * Theme.dp : parent.height + 4 * Theme.dp
    // Under the middle of its glyph, but inside the window.
    x: shown ? Math.min((parent.width - width) / 2,
                        win.width - parent.mapToItem(null, 0, 0).x - width - 8 * Theme.dp) : 0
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
