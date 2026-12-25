import QtQuick 2.15
import Fylz 1.0
import "."

// A menu. `entries` is a list of {text, glyph, hint, checked, danger, enabled, action} or null for
// a gap; entries whose `when` is false are left out.
Item {
    id: popup

    property var entries: []
    property bool shown: false
    property int current: -1
    property point wanted // where the pointer was

    anchors.fill: parent
    visible: shown
    z: 40

    function open(x, y, list) {
        var kept = []
        for (var i = 0; i < list.length; ++i) {
            var entry = list[i]
            if (entry === null) {
                if (kept.length > 0 && kept[kept.length - 1] !== null)
                    kept.push(null)
            } else if (entry.when === undefined || entry.when) {
                kept.push(entry)
            }
        }
        if (kept.length > 0 && kept[kept.length - 1] === null)
            kept.pop()
        entries = kept
        current = -1
        wanted = Qt.point(x, y)
        shown = true
        popup.forceActiveFocus()
    }
    function close() {
        if (!shown)
            return
        shown = false
        win.focusRows()
    }
    function run(entry) {
        if (!entry || entry.enabled === false)
            return
        close()
        entry.action()
    }
    function step(by) {
        for (var i = 0; i < entries.length; ++i) {
            current = (current + by + entries.length) % entries.length
            if (entries[current] !== null && entries[current].enabled !== false)
                return
        }
    }

    Keys.onEscapePressed: popup.close()
    Keys.onBackPressed: popup.close()
    Keys.onDownPressed: popup.step(1)
    Keys.onUpPressed: popup.step(-1)
    Keys.onReturnPressed: popup.run(entries[current])
    Keys.onEnterPressed: popup.run(entries[current])

    MouseArea {
        anchors.fill: parent
        hoverEnabled: true
        acceptedButtons: Qt.AllButtons
        onPressed: popup.close()
        onWheel: popup.close()
    }

    Rectangle {
        anchors.fill: card
        anchors.margins: -1
        anchors.topMargin: 3 * Theme.dp
        anchors.bottomMargin: -5 * Theme.dp
        radius: card.radius
        color: Theme.shadow
    }

    Rectangle {
        id: card
        // Kept inside the window, also once the lines have been laid out.
        x: Math.max(8 * Theme.dp, Math.min(popup.wanted.x, popup.width - width - 8 * Theme.dp))
        y: Math.max(8 * Theme.dp, Math.min(popup.wanted.y, popup.height - height - 8 * Theme.dp))
        width: 236 * Theme.dp
        height: column.height + 16 * Theme.dp
        radius: 20 * Theme.dp
        color: Theme.raised

        MouseArea { anchors.fill: parent }

        Column {
            id: column
            y: 8 * Theme.dp
            width: parent.width
            Repeater {
                model: popup.entries.length
                delegate: Item {
                    id: line
                    // Looked up, not handed over by the model: that would drop the functions.
                    readonly property var entry: popup.entries[index] || null
                    width: column.width
                    height: (entry ? (win.touch ? 46 : 38) : 9) * Theme.dp

                    Rectangle {
                        visible: line.entry !== null
                        anchors.fill: parent
                        anchors.leftMargin: 8 * Theme.dp
                        anchors.rightMargin: 8 * Theme.dp
                        radius: 14 * Theme.dp
                        color: (area.containsMouse || popup.current === index) && line.entry
                               && line.entry.enabled !== false ? Theme.hover : "transparent"
                    }
                    Glyph {
                        id: glyph
                        visible: line.entry !== null && !!line.entry.glyph
                        name: visible ? line.entry.glyph : ""
                        color: words.color
                        width: 19 * Theme.dp
                        height: width
                        x: 20 * Theme.dp
                        anchors.verticalCenter: parent.verticalCenter
                    }
                    Label {
                        id: words
                        x: 50 * Theme.dp
                        anchors.verticalCenter: parent.verticalCenter
                        width: parent.width - x - 20 * Theme.dp - hint.width
                        text: line.entry ? line.entry.text : ""
                        color: line.entry && line.entry.danger ? Theme.danger : Theme.ink
                        opacity: line.entry && line.entry.enabled === false ? 0.35 : 1
                    }
                    Label {
                        id: hint
                        anchors.right: parent.right
                        anchors.rightMargin: 20 * Theme.dp
                        anchors.verticalCenter: parent.verticalCenter
                        text: line.entry && line.entry.hint && !win.touch ? line.entry.hint : ""
                        color: Theme.faint
                        font.pixelSize: Theme.small
                    }
                    Glyph {
                        visible: !!line.entry && line.entry.checked === true
                        name: "check"
                        color: Theme.accent
                        width: 18 * Theme.dp
                        height: width
                        anchors.right: parent.right
                        anchors.rightMargin: 18 * Theme.dp
                        anchors.verticalCenter: parent.verticalCenter
                    }
                    MouseArea {
                        id: area
                        anchors.fill: parent
                        hoverEnabled: true
                        enabled: line.entry !== null
                        onClicked: popup.run(line.entry)
                        Accessible.role: Accessible.MenuItem
                        Accessible.name: words.text
                    }
                }
            }
        }
    }
}
