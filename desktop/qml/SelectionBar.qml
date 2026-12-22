import QtQuick 2.15
import Fylz 1.0
import "."

// What can be done with what is selected, within reach of a thumb. On a wide window the same bar
// floats over the foot of the list.
Rectangle {
    id: bar

    // {glyph, label, action, when}
    property var actions: []
    // One more in words, when a glyph alone would not say it.
    property string say
    signal said()
    property string lead
    property bool shown: false
    signal dismissed()

    readonly property var kept: actions.filter(function(a) { return a.when === undefined || a.when })

    width: row.width + 16 * Theme.dp
    height: 56 * Theme.dp
    radius: height / 2
    color: Theme.raised
    visible: opacity > 0
    opacity: shown ? 1 : 0
    Behavior on opacity { NumberAnimation { duration: Theme.quick } }

    Rectangle {
        anchors.fill: parent
        anchors.margins: -1
        anchors.topMargin: 3 * Theme.dp
        anchors.bottomMargin: -4 * Theme.dp
        radius: height / 2
        color: Theme.shadow
        z: -1
    }
    // The shadow is a child, and children draw over their parent's own colour.
    Rectangle {
        anchors.fill: parent
        radius: height / 2
        color: Theme.raised
    }
    MouseArea { anchors.fill: parent; hoverEnabled: true }

    Row {
        id: row
        x: 8 * Theme.dp
        anchors.verticalCenter: parent.verticalCenter
        spacing: 2 * Theme.dp

        IconButton {
            glyph: "close"
            label: qsTr("Let go")
            color: Theme.quiet
            onClicked: bar.dismissed()
        }
        Label {
            text: bar.lead
            font.weight: Font.DemiBold
            anchors.verticalCenter: parent.verticalCenter
            rightPadding: 10 * Theme.dp
            width: Math.min(implicitWidth, 170 * Theme.dp)
        }
        Repeater {
            model: bar.kept.length
            delegate: IconButton {
                readonly property var entry: bar.kept[index] || ({})
                tipAbove: true
                glyph: entry.glyph || ""
                label: entry.label || ""
                onClicked: entry.action()
            }
        }
        Pill {
            visible: bar.say !== ""
            text: bar.say
            primary: true
            anchors.verticalCenter: parent.verticalCenter
            onClicked: bar.said()
        }
    }
}
