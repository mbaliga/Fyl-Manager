import QtQuick 2.15
import Fylz 1.0
import "."

// Play, pause and a line to drag along.
Item {
    id: transport

    property bool playing: false
    property bool failed: false
    property real duration: 0
    property real position: 0
    signal toggled()
    signal sought(real at)

    function clock(ms) {
        var s = Math.max(0, Math.floor(ms / 1000))
        var two = function(n) { return n < 10 ? "0" + n : "" + n }
        var h = Math.floor(s / 3600)
        return (h > 0 ? h + ":" + two(Math.floor(s / 60) % 60) : Math.floor(s / 60)) + ":" + two(s % 60)
    }

    Loader {
        anchors.fill: parent
        active: transport.failed
        source: "PreviewNone.qml"
    }

    Glyph {
        visible: preview.kind === "audio" && !transport.failed
        anchors.centerIn: parent
        anchors.verticalCenterOffset: -50 * Theme.dp
        width: 96 * Theme.dp
        height: width
        name: "audio"
        weight: 0.8
        color: Theme.accent
    }

    MouseArea {
        anchors.fill: parent
        anchors.bottomMargin: 88 * Theme.dp
        enabled: !transport.failed
        onClicked: transport.toggled()
    }

    Item {
        visible: !transport.failed
        anchors.bottom: parent.bottom
        anchors.bottomMargin: 24 * Theme.dp
        anchors.horizontalCenter: parent.horizontalCenter
        width: Math.min(parent.width - 40 * Theme.dp, 640 * Theme.dp)
        height: 44 * Theme.dp

        IconButton {
            id: play
            glyph: transport.playing ? "pause" : "play"
            label: transport.playing ? qsTr("Pause") : qsTr("Play")
            color: Theme.accent
            anchors.verticalCenter: parent.verticalCenter
            onClicked: transport.toggled()
        }
        Label {
            id: now
            anchors.left: play.right
            anchors.leftMargin: 6 * Theme.dp
            anchors.verticalCenter: parent.verticalCenter
            text: transport.clock(transport.position)
            color: Theme.quiet
            font.pixelSize: Theme.small
        }
        Item {
            id: track
            anchors.left: now.right
            anchors.leftMargin: 14 * Theme.dp
            anchors.right: end.left
            anchors.rightMargin: 14 * Theme.dp
            height: parent.height
            readonly property real part: transport.duration > 0 ? Math.min(1, transport.position / transport.duration) : 0
            Rectangle {
                anchors.verticalCenter: parent.verticalCenter
                width: parent.width
                height: 4 * Theme.dp
                radius: height / 2
                color: Theme.field
                Rectangle {
                    width: parent.width * track.part
                    height: parent.height
                    radius: height / 2
                    color: Theme.accent
                }
            }
            Rectangle {
                width: 14 * Theme.dp
                height: width
                radius: width / 2
                color: Theme.accent
                x: track.part * (track.width - width)
                anchors.verticalCenter: parent.verticalCenter
            }
            MouseArea {
                anchors.fill: parent
                enabled: transport.duration > 0
                function go(x) { transport.sought(Math.max(0, Math.min(1, x / width)) * transport.duration) }
                onPressed: function(mouse) { go(mouse.x) }
                onPositionChanged: function(mouse) { go(mouse.x) }
            }
        }
        Label {
            id: end
            anchors.right: parent.right
            anchors.verticalCenter: parent.verticalCenter
            text: transport.clock(transport.duration)
            color: Theme.quiet
            font.pixelSize: Theme.small
        }
    }
}
