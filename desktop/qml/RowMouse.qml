import QtQuick 2.15
import "."

// The pointer over one row, finger or mouse.
MouseArea {
    id: area

    property var owner // the Rows this is in
    property int row

    anchors.fill: parent
    hoverEnabled: !win.touch
    // A mouse drags files; only a finger drags the list.
    preventStealing: !win.touch
    drag.target: !win.touch && win.canCarry ? cargo : null
    drag.threshold: 10 * Theme.dp
    drag.onActiveChanged: {
        if (!drag.active)
            return
        if (rows.selectedPaths().indexOf(rows.get(row).path) < 0)
            rows.selectOnly(row)
        cargo.paths = rows.selectedPaths()
        win.dragging = true
        cargo.Drag.active = true
        // The system's own drag has run and ended by now.
        cargo.Drag.active = false
        win.dragging = false
    }
    Item {
        id: cargo
        property var paths: []
        Drag.dragType: Drag.Automatic
        Drag.supportedActions: Qt.CopyAction | Qt.MoveAction
        Drag.mimeData: ({ "text/uri-list": paths.map(fylz.urlOf).join("\r\n") + "\r\n" })
    }
    acceptedButtons: Qt.LeftButton | Qt.RightButton

    function byFinger(mouse) {
        return mouse.source !== Qt.MouseEventNotSynthesized
    }

    onPressed: function(mouse) {
        win.touch = byFinger(mouse)
        owner.forceActiveFocus()
    }
    onClicked: function(mouse) {
        if (mouse.button === Qt.RightButton) {
            if (!rows.get(row).path || rows.selectedPaths().indexOf(rows.get(row).path) < 0)
                rows.selectOnly(row)
            owner.at = row
            var at = mapToItem(win.contentItem, mouse.x, mouse.y)
            owner.menuWanted(row, at.x, at.y)
            return
        }
        owner.press(row, mouse, byFinger(mouse))
    }
    onDoubleClicked: function(mouse) {
        if (mouse.button === Qt.LeftButton && !byFinger(mouse))
            owner.activated(row)
    }
    onPressAndHold: function(mouse) {
        if (byFinger(mouse) || win.touch)
            rows.toggle(row)
    }
}
