import QtQuick 2.15
import Fylz 1.0
import "."

// Where we are, the way back, and search.
Item {
    id: header

    property bool searching: false
    property alias searchField: search

    signal menuWanted(real x, real y)

    height: column.height + 26 * Theme.dp

    function startSearch() {
        if (win.place.kind !== "folder" && win.place.kind !== "search")
            return
        searching = true
        search.text = win.place.kind === "search" ? win.place.query : ""
        search.focusAll()
    }
    function stopSearch() {
        searching = false
        delay.stop()
        if (win.place.kind === "search")
            win.back()
        win.focusRows()
    }

    Timer {
        id: delay
        interval: 280
        onTriggered: win.search(search.text)
    }

    IconButton {
        id: left
        x: 12 * Theme.dp
        y: 16 * Theme.dp
        readonly property bool opensDrawer: !win.wide
            && (win.past.length === 0 || (win.place.kind === "folder" && win.place.path === fylz.home))
        visible: opensDrawer || win.past.length > 0 || win.wide
        enabled: opensDrawer || win.past.length > 0
        glyph: opensDrawer ? "menu" : "back"
        label: opensDrawer ? qsTr("Places") : qsTr("Back")
        onClicked: opensDrawer ? win.openDrawer() : win.back()
    }

    Column {
        id: column
        anchors.left: left.right
        anchors.leftMargin: 8 * Theme.dp
        anchors.right: tools.left
        anchors.rightMargin: 8 * Theme.dp
        y: 16 * Theme.dp
        spacing: 0

        Item {
            width: parent.width
            height: 40 * Theme.dp
            Label {
                visible: !header.searching
                anchors.fill: parent
                verticalAlignment: Text.AlignVCenter
                text: win.placeName
                font.pixelSize: Theme.title
                font.weight: Font.DemiBold
                elide: Text.ElideMiddle
                Accessible.role: Accessible.Heading
                Accessible.name: text
            }
            Field {
                id: search
                visible: header.searching
                width: Math.min(parent.width, 460 * Theme.dp)
                height: parent.height
                glyph: "search"
                hint: qsTr("Search in %1").arg(fylz.nameOf(win.place.path || ""))
                onTextChanged: if (header.searching) delay.restart()
                onAccepted: { delay.stop(); win.search(text); win.focusRows() }
                onEscaped: header.stopSearch()
            }
        }

        Flickable {
            id: trail
            width: parent.width
            height: 26 * Theme.dp
            contentWidth: crumbs.width
            contentX: Math.max(0, contentWidth - width)
            clip: true
            interactive: contentWidth > width
            boundsBehavior: Flickable.StopAtBounds
            visible: win.trail.length > 1
            Row {
                id: crumbs
                Repeater {
                    model: win.trail
                    delegate: Row {
                        id: step
                        readonly property bool last: index === win.trail.length - 1
                        height: trail.height
                        Rectangle {
                            width: words.implicitWidth + 12 * Theme.dp
                            height: 24 * Theme.dp
                            radius: height / 2
                            anchors.verticalCenter: parent.verticalCenter
                            color: area.pressed ? Theme.press : area.containsMouse && !step.last ? Theme.hover : "transparent"
                            Label {
                                id: words
                                anchors.centerIn: parent
                                text: modelData.name
                                color: step.last ? Theme.quiet : Theme.faint
                                font.pixelSize: Theme.small
                            }
                            MouseArea {
                                id: area
                                anchors.fill: parent
                                hoverEnabled: true
                                enabled: !step.last
                                onClicked: win.go(modelData.place)
                                Accessible.role: Accessible.Link
                                Accessible.name: modelData.name
                            }
                        }
                        Glyph {
                            visible: !step.last
                            name: "forward"
                            color: Theme.faint
                            width: 11 * Theme.dp
                            height: width
                            weight: 2
                            anchors.verticalCenter: parent.verticalCenter
                        }
                    }
                }
            }
        }
    }

    Row {
        id: tools
        anchors.right: parent.right
        anchors.rightMargin: 12 * Theme.dp
        y: 16 * Theme.dp

        IconButton {
            visible: header.searching
            glyph: "close"
            label: qsTr("Close search")
            onClicked: header.stopSearch()
        }
        IconButton {
            visible: !header.searching && win.place.kind === "folder"
            glyph: "search"
            label: qsTr("Search")
            onClicked: header.startSearch()
        }
        IconButton {
            visible: win.wide || !header.searching
            glyph: win.view === "grid" ? "list" : "grid"
            label: win.view === "grid" ? qsTr("Show as a list") : qsTr("Show as icons")
            onClicked: win.setView(win.view === "grid" ? "list" : "grid")
        }
        IconButton {
            id: more
            glyph: "more"
            label: qsTr("More")
            onClicked: {
                var at = mapToItem(win.contentItem, width, height)
                header.menuWanted(at.x, at.y)
            }
        }
    }
}
