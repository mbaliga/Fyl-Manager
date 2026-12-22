import QtQuick 2.15
import Fylz 1.0
import "."

// Places. A column of a wide window, a drawer of a narrow one.
Rectangle {
    id: side

    signal chosen(var place)

    color: Theme.pane

    Label {
        id: name
        x: 28 * Theme.dp
        y: 22 * Theme.dp
        text: "Fylz"
        font.pixelSize: Theme.title
        font.weight: Font.DemiBold
    }

    ListView {
        id: places
        anchors.top: name.bottom
        anchors.topMargin: 16 * Theme.dp
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.bottom: parent.bottom
        anchors.bottomMargin: 12 * Theme.dp
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        model: {
            var list = fylz.places.slice()
            list.push({ name: qsTr("Trash"), path: "", icon: "trash" })
            return list
        }
        delegate: Item {
            id: line
            readonly property var place: modelData
            readonly property bool here: place.icon === "trash"
                                         ? win.place.kind === "trash"
                                         : win.place.kind === "folder" && win.place.path === place.path
            // Folders of the home first, then drives, then the trash: a little air between.
            readonly property bool first: index > 0 && (place.icon === "trash"
                || (place.icon === "drive" && fylz.places[index - 1].icon !== "drive"))
            width: places.width
            height: ((win.touch ? 48 : 40) + (first ? 14 : 0)) * Theme.dp

            Rectangle {
                anchors.fill: parent
                anchors.topMargin: (line.first ? 15 : 1) * Theme.dp
                anchors.bottomMargin: 1 * Theme.dp
                anchors.leftMargin: 12 * Theme.dp
                anchors.rightMargin: 12 * Theme.dp
                radius: height / 2
                color: line.here ? Theme.chosen : drop.containsDrag ? Theme.press
                     : area.pressed ? Theme.press : area.containsMouse ? Theme.hover : "transparent"

                Glyph {
                    id: glyph
                    name: line.place.icon
                    color: line.here ? Theme.accent : Theme.quiet
                    x: 16 * Theme.dp
                    width: 20 * Theme.dp
                    height: width
                    anchors.verticalCenter: parent.verticalCenter
                }
                Label {
                    anchors.left: glyph.right
                    anchors.leftMargin: 14 * Theme.dp
                    anchors.right: parent.right
                    anchors.rightMargin: 14 * Theme.dp
                    anchors.verticalCenter: parent.verticalCenter
                    text: line.place.name
                    font.weight: line.here ? Font.DemiBold : Font.Normal
                }
                MouseArea {
                    id: area
                    anchors.fill: parent
                    hoverEnabled: true
                    onClicked: side.chosen(line.place)
                    Accessible.role: Accessible.Button
                    Accessible.name: line.place.name
                }
                DropArea {
                    id: drop
                    anchors.fill: parent
                    keys: ["text/uri-list"]
                    onDropped: function(event) {
                        var paths = fylz.pathsOf(event.urls)
                        if (paths.length === 0)
                            return
                        event.accept(Qt.CopyAction)
                        if (line.place.icon === "trash")
                            jobs.start({ op: "trash", paths: paths })
                        else
                            win.bring(paths, false, line.place.path)
                    }
                }
            }
        }
    }
}
