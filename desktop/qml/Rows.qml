import QtQuick 2.15
import Fylz 1.0
import "."

// The contents of a place, as lines or as tiles. Which gesture means what is decided once, in
// `press`, for both.
Item {
    id: view

    readonly property bool tiles: win.view === "grid"
    readonly property Flickable current: tiles ? grid : list
    property int at: -1

    signal activated(int row)
    signal menuWanted(int row, real x, real y)

    readonly property bool columns: !tiles && width > 560 * Theme.dp

    function reveal(row) {
        if (row < 0)
            return
        at = row
        if (tiles)
            grid.positionViewAtIndex(row, GridView.Contain)
        else
            list.positionViewAtIndex(row, ListView.Contain)
    }
    function toTop() {
        at = -1
        list.positionViewAtBeginning()
        grid.positionViewAtBeginning()
    }

    // A finger opens with a tap and selects by holding; a mouse selects with a click and opens
    // with two, as every desktop does.
    function press(row, mouse, finger) {
        at = row
        if (finger) {
            if (rows.selectedCount > 0)
                rows.toggle(row)
            else
                view.activated(row)
        } else if (mouse.modifiers & Qt.ShiftModifier) {
            rows.selectTo(row)
        } else if (mouse.modifiers & Qt.ControlModifier) {
            rows.toggle(row)
        } else {
            rows.selectOnly(row)
        }
    }

    function move(by, extend) {
        if (rows.count === 0)
            return
        var next = at < 0 ? (by > 0 ? 0 : rows.count - 1)
                          : Math.max(0, Math.min(rows.count - 1, at + by))
        if (extend)
            rows.selectTo(next)
        else
            rows.selectOnly(next)
        reveal(next)
    }

    property string typed
    Timer { id: typing; interval: 900; onTriggered: view.typed = "" }

    Keys.onPressed: function(event) {
        var extend = event.modifiers & Qt.ShiftModifier
        var page = Math.max(1, Math.floor(view.height / (tiles ? grid.cellHeight : list.lineHeight)) - 1)
        var across = tiles ? grid.across : 1
        if (event.key === Qt.Key_Down)
            move(across, extend)
        else if (event.key === Qt.Key_Up)
            move(-across, extend)
        else if (event.key === Qt.Key_Right && tiles)
            move(1, extend)
        else if (event.key === Qt.Key_Left && tiles)
            move(-1, extend)
        else if (event.key === Qt.Key_PageDown)
            move(page * across, extend)
        else if (event.key === Qt.Key_PageUp)
            move(-page * across, extend)
        else if (event.key === Qt.Key_Home)
            move(-rows.count, extend)
        else if (event.key === Qt.Key_End)
            move(rows.count, extend)
        else if ((event.key === Qt.Key_Return || event.key === Qt.Key_Enter) && !(event.modifiers & Qt.AltModifier))
            view.activated(at)
        else if (event.text.length === 1 && event.text > " " && !(event.modifiers & (Qt.ControlModifier | Qt.AltModifier | Qt.MetaModifier))) {
            typed += event.text
            typing.restart()
            var found = rows.find(typed, at)
            if (found >= 0) {
                rows.selectOnly(found)
                reveal(found)
            }
        } else {
            return
        }
        event.accepted = true
    }

    ListView {
        id: list
        readonly property real lineHeight: (view.columns && !win.touch ? 44 : 62) * Theme.dp
        anchors.fill: parent
        visible: !view.tiles
        model: view.tiles ? null : rows
        clip: true
        reuseItems: true
        boundsBehavior: Flickable.DragAndOvershootBounds
        topMargin: 4 * Theme.dp
        bottomMargin: win.footRoom
        cacheBuffer: 600 * Theme.dp

        delegate: Item {
            id: line
            width: list.width
            height: list.lineHeight
            Accessible.role: Accessible.ListItem
            Accessible.name: file_name
            Accessible.selected: file_selected

            Rectangle {
                anchors.fill: parent
                anchors.leftMargin: 12 * Theme.dp
                anchors.rightMargin: 12 * Theme.dp
                anchors.topMargin: 1
                anchors.bottomMargin: 1
                radius: 16 * Theme.dp
                color: file_selected ? Theme.chosen
                     : area.pressed && win.touch ? Theme.press
                     : area.containsMouse ? Theme.hover : "transparent"
                border.width: view.activeFocus && view.at === index && !file_selected ? 1 : 0
                border.color: Theme.faint
            }

            FileIcon {
                id: icon
                x: 26 * Theme.dp
                width: (view.columns && !win.touch ? 26 : 34) * Theme.dp
                height: width
                anchors.verticalCenter: parent.verticalCenter
                kind: file_class
                path: win.inArchive ? "" : file_path
                modified: file_modified
                broken: file_broken
            }

            Column {
                anchors.left: icon.right
                anchors.leftMargin: 14 * Theme.dp
                anchors.right: view.columns ? when.left : parent.right
                anchors.rightMargin: (view.columns ? 16 : 28) * Theme.dp
                anchors.verticalCenter: parent.verticalCenter
                spacing: 2 * Theme.dp
                Row {
                    width: parent.width
                    spacing: 6 * Theme.dp
                    Label {
                        text: file_name
                        elide: Text.ElideMiddle
                        width: Math.min(implicitWidth, parent.width - (mark.visible ? mark.width + 6 * Theme.dp : 0))
                    }
                    Glyph {
                        id: mark
                        visible: file_link === true || file_encrypted === true
                        name: file_encrypted === true ? "lock" : "link"
                        width: 14 * Theme.dp
                        height: width
                        color: Theme.faint
                        anchors.verticalCenter: parent.verticalCenter
                    }
                }
                Label {
                    visible: text !== ""
                    width: parent.width
                    color: Theme.quiet
                    font.pixelSize: Theme.small
                    elide: Text.ElideMiddle
                    text: {
                        if (win.place.kind === "search")
                            return fylz.tidy(fylz.parentOf(file_path))
                        if (win.place.kind === "trash")
                            return fylz.tidy(fylz.parentOf(file_original))
                        if (view.columns)
                            return ""
                        var parts = []
                        if (!file_folder)
                            parts.push(fylz.size(file_size))
                        if (file_modified > 0)
                            parts.push(fylz.date(file_modified))
                        return parts.join("  \u00b7  ")
                    }
                }
            }

            Label {
                id: when
                visible: view.columns
                width: 104 * Theme.dp
                anchors.right: bytes.left
                anchors.verticalCenter: parent.verticalCenter
                color: Theme.quiet
                font.pixelSize: Theme.small
                text: fylz.date(win.place.kind === "trash" ? file_deleted : file_modified)
            }
            Label {
                id: bytes
                visible: view.columns
                width: 74 * Theme.dp
                anchors.right: parent.right
                anchors.rightMargin: 30 * Theme.dp
                anchors.verticalCenter: parent.verticalCenter
                horizontalAlignment: Text.AlignRight
                color: Theme.quiet
                font.pixelSize: Theme.small
                text: file_folder ? "" : fylz.size(file_size)
            }

            RowMouse { id: area; owner: view; row: index }
            FolderDrop { }
        }
    }

    GridView {
        id: grid
        readonly property int across: Math.max(1, Math.floor((width - 24 * Theme.dp) / (124 * Theme.dp)))
        anchors.fill: parent
        anchors.leftMargin: 12 * Theme.dp
        anchors.rightMargin: 12 * Theme.dp
        visible: view.tiles
        model: view.tiles ? rows : null
        clip: true
        topMargin: 4 * Theme.dp
        bottomMargin: win.footRoom
        cellWidth: Math.floor(width / across)
        cellHeight: 142 * Theme.dp
        cacheBuffer: 600 * Theme.dp

        delegate: Item {
            width: grid.cellWidth
            height: grid.cellHeight
            Accessible.role: Accessible.ListItem
            Accessible.name: file_name
            Accessible.selected: file_selected

            Rectangle {
                anchors.fill: parent
                anchors.margins: 3 * Theme.dp
                radius: 20 * Theme.dp
                color: file_selected ? Theme.chosen
                     : tileArea.pressed && win.touch ? Theme.press
                     : tileArea.containsMouse ? Theme.hover : "transparent"
                border.width: view.activeFocus && view.at === index && !file_selected ? 1 : 0
                border.color: Theme.faint
            }
            FileIcon {
                id: tile
                width: 72 * Theme.dp
                height: width
                y: 14 * Theme.dp
                anchors.horizontalCenter: parent.horizontalCenter
                kind: file_class
                path: win.inArchive ? "" : file_path
                modified: file_modified
                broken: file_broken
            }
            Label {
                anchors.top: tile.bottom
                anchors.topMargin: 8 * Theme.dp
                anchors.horizontalCenter: parent.horizontalCenter
                width: parent.width - 18 * Theme.dp
                horizontalAlignment: Text.AlignHCenter
                text: file_name
                font.pixelSize: Theme.small
                wrapMode: Text.WrapAtWordBoundaryOrAnywhere
                maximumLineCount: 2
            }
            RowMouse { id: tileArea; owner: view; row: index }
            FolderDrop { }
        }
    }

    // Beside the rows: a click lets go of the selection, the right button offers what the place can do.
    MouseArea {
        anchors.fill: parent
        z: -1
        acceptedButtons: Qt.LeftButton | Qt.RightButton
        onPressAndHold: function(mouse) {
            var at = mapToItem(win.contentItem, mouse.x, mouse.y)
            view.menuWanted(-1, at.x, at.y)
        }
        onClicked: function(mouse) {
            rows.clearSelection()
            view.forceActiveFocus()
            if (mouse.button === Qt.RightButton) {
                var at = mapToItem(win.contentItem, mouse.x, mouse.y)
                view.menuWanted(-1, at.x, at.y)
            }
        }
    }

    ScrollMark { flickable: view.current }
}
