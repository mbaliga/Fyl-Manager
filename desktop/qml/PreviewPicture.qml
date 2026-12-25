import QtQuick 2.15
import "."

// Fits the window; pinch, wheel or double-click to look closer.
Flickable {
    id: board

    property real zoom: 1
    readonly property bool closer: zoom > 1.001

    clip: true
    contentWidth: width * zoom
    contentHeight: height * zoom
    interactive: closer
    boundsBehavior: Flickable.StopAtBounds

    function look(by, x, y) {
        var next = Math.max(1, Math.min(8, zoom * by))
        if (next === zoom)
            return
        var fx = (contentX + x) / contentWidth
        var fy = (contentY + y) / contentHeight
        zoom = next
        contentX = Math.max(0, Math.min(contentWidth - width, fx * contentWidth - x))
        contentY = Math.max(0, Math.min(contentHeight - height, fy * contentHeight - y))
    }

    PinchArea {
        width: board.contentWidth
        height: board.contentHeight
        property real before: 1
        onPinchStarted: before = board.zoom
        onPinchUpdated: function(pinch) {
            board.look(before * pinch.scale / board.zoom, pinch.center.x - board.contentX, pinch.center.y - board.contentY)
        }

        Image {
            anchors.fill: parent
            anchors.margins: board.closer ? 0 : 24 * Theme.dp
            anchors.topMargin: board.closer ? 0 : 4 * Theme.dp
            asynchronous: true
            autoTransform: true
            fillMode: Image.PreserveAspectFit
            // More than any screen shows, less than a camera makes.
            sourceSize.width: 3200
            sourceSize.height: 3200
            source: fylz.thumbnail(preview.item.path, preview.item.modified)
            smooth: true
            visible: status === Image.Ready
        }
        Label {
            visible: parent.children[0].status === Image.Error
            anchors.centerIn: parent
            text: qsTr("This picture can't be shown here.")
            color: Theme.quiet
        }
        MouseArea {
            anchors.fill: parent
            onWheel: function(wheel) {
                board.look(wheel.angleDelta.y > 0 ? 1.18 : 1 / 1.18, wheel.x - board.contentX, wheel.y - board.contentY)
            }
            onDoubleClicked: function(mouse) {
                if (board.closer) {
                    board.zoom = 1
                    board.contentX = 0
                    board.contentY = 0
                } else {
                    board.look(2.5, mouse.x, mouse.y)
                }
            }
        }
    }
}
