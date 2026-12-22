import QtQuick 2.15
import "."

// The pointer over one row, finger or mouse.
MouseArea {
    id: area

    property var view
    property int row

    anchors.fill: parent
    hoverEnabled: !win.touch
    acceptedButtons: Qt.LeftButton | Qt.RightButton

    function byFinger(mouse) {
        return mouse.source !== Qt.MouseEventNotSynthesized
    }

    onPressed: function(mouse) {
        win.touch = byFinger(mouse)
        view.forceActiveFocus()
    }
    onClicked: function(mouse) {
        if (mouse.button === Qt.RightButton) {
            if (!rows.get(row).path || rows.selectedPaths.indexOf(rows.get(row).path) < 0)
                rows.selectOnly(row)
            view.at = row
            var at = mapToItem(win.contentItem, mouse.x, mouse.y)
            view.menuWanted(row, at.x, at.y)
            return
        }
        view.press(row, mouse, byFinger(mouse))
    }
    onDoubleClicked: function(mouse) {
        if (mouse.button === Qt.LeftButton && !byFinger(mouse))
            view.activated(row)
    }
    onPressAndHold: function(mouse) {
        if (byFinger(mouse) || win.touch)
            rows.toggle(row)
    }
}
