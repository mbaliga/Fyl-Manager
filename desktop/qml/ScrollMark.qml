import QtQuick 2.15
import "."

// A thin mark at the edge that says where one is, and can be dragged with a mouse.
Item {
    id: mark

    property Flickable flickable
    readonly property real full: flickable ? flickable.contentHeight + flickable.topMargin + flickable.bottomMargin : 0
    readonly property bool needed: flickable !== null && full > height + 1

    anchors.right: parent.right
    anchors.top: parent.top
    anchors.bottom: parent.bottom
    width: 10 * Theme.dp
    visible: needed
    z: 5

    Rectangle {
        id: thumb
        x: 3 * Theme.dp
        width: (area.containsMouse || area.pressed ? 6 : 4) * Theme.dp
        radius: width / 2
        height: Math.max(36 * Theme.dp, mark.height * mark.height / Math.max(1, mark.full))
        color: Theme.faint
        opacity: area.pressed || area.containsMouse ? 0.9 : mark.flickable && mark.flickable.moving ? 0.7 : 0.3
        Behavior on opacity { NumberAnimation { duration: Theme.calm } }
        y: mark.flickable
           ? (mark.flickable.contentY - mark.flickable.originY + mark.flickable.topMargin)
             / Math.max(1, mark.full - mark.height) * (mark.height - height) : 0
    }

    MouseArea {
        id: area
        anchors.fill: parent
        hoverEnabled: true
        enabled: !win.touch
        property real grip: 0
        onPressed: function(mouse) {
            grip = mouse.y >= thumb.y && mouse.y <= thumb.y + thumb.height ? mouse.y - thumb.y : thumb.height / 2
            go(mouse.y)
        }
        onPositionChanged: function(mouse) { if (pressed) go(mouse.y) }
        function go(y) {
            var part = Math.max(0, Math.min(1, (y - grip) / Math.max(1, mark.height - thumb.height)))
            mark.flickable.contentY = part * (mark.full - mark.height) + mark.flickable.originY - mark.flickable.topMargin
        }
    }
}
