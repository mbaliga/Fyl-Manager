import QtQuick 2.15
import "."

// One of a few, side by side in one capsule.
Rectangle {
    id: choice

    property var options: [] // [value, text]
    property string value
    signal chosen(string value)

    implicitHeight: 44 * Theme.dp
    radius: height / 2
    color: Theme.field

    Row {
        anchors.fill: parent
        anchors.margins: 4 * Theme.dp
        Repeater {
            model: choice.options
            delegate: Rectangle {
                id: part
                readonly property bool on: modelData[0] === choice.value
                width: parent.width / choice.options.length
                height: parent.height
                radius: height / 2
                color: on ? Theme.raised : "transparent"
                border.width: activeFocus ? Math.max(1, Theme.dp) : 0
                border.color: Theme.accent
                activeFocusOnTab: true
                Accessible.role: Accessible.RadioButton
                Accessible.name: modelData[1]
                Accessible.checked: on
                Keys.onSpacePressed: choice.chosen(modelData[0])
                Label {
                    anchors.centerIn: parent
                    text: modelData[1]
                    font.pixelSize: Theme.small
                    font.weight: part.on ? Font.DemiBold : Font.Normal
                    color: part.on ? Theme.ink : Theme.quiet
                }
                MouseArea {
                    anchors.fill: parent
                    onClicked: choice.chosen(modelData[0])
                }
            }
        }
    }
}
