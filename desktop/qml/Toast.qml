import QtQuick 2.15
import Fylz 1.0
import "."

// What just happened, and what is still going on, in one capsule each.
Column {
    id: toast

    property string message
    property bool bad: false
    property string actionText
    property var action: null

    spacing: 8 * Theme.dp

    function say(text, isBad) {
        message = text
        bad = isBad === true
        actionText = ""
        action = null
        hide.interval = bad ? 7000 : 3500
        hide.restart()
    }
    function offer(text, label, work) {
        say(text)
        actionText = label
        action = work
        hide.interval = 8000
        hide.restart()
    }

    Timer { id: hide; onTriggered: toast.message = "" }

    Repeater {
        model: jobs.active.length // not the list: a new list each tick would remake the button
        delegate: Rectangle {
            id: capsule
            readonly property var job: jobs.active[index] || ({ op: "", fraction: -1 })
            anchors.horizontalCenter: parent.horizontalCenter
            width: Math.min(toast.width, 380 * Theme.dp)
            height: 56 * Theme.dp
            radius: height / 2
            color: Theme.ink

            Column {
                anchors.left: parent.left
                anchors.leftMargin: 24 * Theme.dp
                anchors.right: stop.left
                anchors.rightMargin: 8 * Theme.dp
                anchors.verticalCenter: parent.verticalCenter
                spacing: 7 * Theme.dp
                Label {
                    width: parent.width
                    color: Theme.ground
                    elide: Text.ElideMiddle
                    font.pixelSize: Theme.small
                    text: capsule.job.stopping ? qsTr("Stopping\u2026")
                        : win.working(capsule.job.op, capsule.job.mode)
                          + (capsule.job.current ? "  " + capsule.job.current : "")
                }
                Rectangle {
                    width: parent.width
                    height: 4 * Theme.dp
                    radius: height / 2
                    color: Theme.quiet
                    clip: true
                    Rectangle {
                        width: parent.width * Math.max(0.02, capsule.job.fraction)
                        height: parent.height
                        radius: height / 2
                        color: Theme.ground
                        visible: capsule.job.fraction >= 0
                    }
                }
            }
            IconButton {
                id: stop
                anchors.right: parent.right
                anchors.rightMargin: 8 * Theme.dp
                anchors.verticalCenter: parent.verticalCenter
                glyph: "close"
                label: ""
                Accessible.name: qsTr("Stop")
                color: Theme.ground
                enabled: !capsule.job.stopping
                onClicked: jobs.cancel(capsule.job.id)
            }
        }
    }

    Rectangle {
        visible: toast.message !== ""
        anchors.horizontalCenter: parent.horizontalCenter
        width: Math.min(toast.width, words.implicitWidth + 48 * Theme.dp
                        + (undo.visible ? undo.width : 0))
        height: Math.max(48 * Theme.dp, words.height + 26 * Theme.dp)
        radius: Math.min(height / 2, 24 * Theme.dp)
        color: toast.bad ? Theme.danger : Theme.ink
        Accessible.role: Accessible.AlertMessage
        Accessible.name: toast.message

        Label {
            id: words
            anchors.left: parent.left
            anchors.leftMargin: 24 * Theme.dp
            anchors.verticalCenter: parent.verticalCenter
            width: Math.min(implicitWidth, toast.width - 48 * Theme.dp - (undo.visible ? undo.width : 0))
            text: toast.message
            color: Theme.ground
            wrapMode: Text.Wrap
            maximumLineCount: 3
        }
        MouseArea {
            anchors.fill: parent
            onClicked: toast.message = ""
        }
        Rectangle {
            id: undo
            visible: toast.actionText !== ""
            anchors.right: parent.right
            anchors.rightMargin: 6 * Theme.dp
            anchors.verticalCenter: parent.verticalCenter
            width: undoWords.implicitWidth + 32 * Theme.dp
            height: 36 * Theme.dp
            radius: height / 2
            color: undoArea.pressed ? Theme.quiet : "transparent"
            Label {
                id: undoWords
                anchors.centerIn: parent
                text: toast.actionText
                color: Theme.dark ? "#1d5a3b" : "#a9dcbf"
                font.weight: Font.DemiBold
            }
            MouseArea {
                id: undoArea
                anchors.fill: parent
                Accessible.role: Accessible.Button
                Accessible.name: toast.actionText
                onClicked: {
                    var work = toast.action
                    toast.message = ""
                    if (work)
                        work()
                }
            }
        }
    }
}
