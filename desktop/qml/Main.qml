import QtQuick 2.15
import QtQuick.Window 2.15
import Fylz 1.0
import "."

Window {
    id: win

    // A folder or an archive given on the command line.
    property string start

    // Where we are: {kind: "folder", path}, {kind: "archive", path, id, inner, encrypted},
    // {kind: "search", path, query} or {kind: "trash"}.
    property var place: ({ kind: "folder", path: fylz.home })
    property var past: []
    property var ahead: []
    // Rows to select once a place has opened: the folder we came out of, the copy that just landed.
    property var bringUp: []

    property string view: fylz.setting("view", "list")
    readonly property bool wide: width >= 720 * Theme.dp
    // Whether the last press was a finger: rows grow and selection works by holding.
    property bool touch: fylz.platform === "ubuntu-touch"
    readonly property bool inArchive: place.kind === "archive"
    readonly property bool canWrite: place.kind === "folder"
    readonly property bool canCarry: place.kind === "folder" || place.kind === "search"
    // Rows of this window are on their way somewhere with the mouse.
    property bool dragging: false
    readonly property real footRoom: 96 * Theme.dp
    readonly property real keyboard: Qt.inputMethod.visible && touch
                                     ? Qt.inputMethod.keyboardRectangle.height / Screen.devicePixelRatio : 0
    // What was copied or cut here and has not been put anywhere yet.
    property var carried: ({ paths: [], cut: false })
    property var passwords: ({}) // of archives opened in this session, never stored

    readonly property string theTrash: fylz.platform === "windows" ? qsTr("the Recycle Bin") : qsTr("the trash")

    readonly property string placeName: {
        switch (place.kind) {
        case "trash": return qsTr("Trash")
        case "search": return place.query
        case "archive": return place.inner !== "" ? place.inner.split("/").pop() : fylz.nameOf(place.path)
        default: return fylz.nameOf(place.path)
        }
    }
    readonly property var trail: {
        if (place.kind === "trash")
            return []
        var folder = place.kind === "archive" ? fylz.parentOf(place.path) : place.path
        var steps = fylz.crumbs(folder).map(function(c) {
            return { name: c.name, place: { kind: "folder", path: c.path } }
        })
        if (place.kind === "search")
            steps.push({ name: qsTr("Search"), place: place })
        if (place.kind === "archive") {
            steps.push({ name: fylz.nameOf(place.path), place: inside("") })
            var parts = place.inner === "" ? [] : place.inner.split("/")
            for (var i = 0; i < parts.length; ++i)
                steps.push({ name: parts[i], place: inside(parts.slice(0, i + 1).join("/")) })
        }
        return steps
    }

    title: placeName
    width: 1080
    height: 720
    minimumWidth: 320
    minimumHeight: 420
    visible: true
    color: Theme.ground

    Component.onCompleted: {
        settle(place)
        if (start !== "")
            openPath(start)
    }
    Connections {
        target: fylz
        function onOpenRequested(path) { win.openPath(path) }
    }

    // A path from outside: the command line, another app, the Dock.
    function openPath(path) {
        fylz.call({ op: "describe", path: path }, function(answer) {
            if (answer.error) {
                toast.say(words(answer.error), true)
            } else if (answer.ok.folder) {
                go({ kind: "folder", path: path })
            } else {
                bringUp = [path]
                go({ kind: "folder", path: fylz.parentOf(path) })
                openItem(answer.ok)
            }
        })
    }

    // --- moving around ---------------------------------------------------------------------------

    function inside(inner) {
        return { kind: "archive", path: place.path, id: place.id, inner: inner, encrypted: place.encrypted }
    }

    function settle(to) {
        place = to
        rows.open(to.kind === "trash" ? { kind: "trash", volumes: fylz.trashVolumes() } : to)
    }

    function same(a, b) {
        return a.kind === b.kind && a.path === b.path && a.inner === b.inner && a.query === b.query
    }

    function go(to) {
        if (same(to, place)) {
            rows.refresh()
            return
        }
        if (to.kind !== "search")
            header.searching = false
        // A search that is being refined is one step back, not one for each letter.
        if (place.kind !== "search" || to.kind !== "search")
            past = past.concat([place])
        ahead = []
        settle(to)
    }

    function back() {
        if (past.length === 0)
            return
        header.searching = false
        var from = place
        var to = past[past.length - 1]
        past = past.slice(0, -1)
        ahead = ahead.concat([from])
        bringUp = [from.kind === "archive" ? (from.inner || from.path) : from.path || ""]
        settle(to)
    }

    function forward() {
        if (ahead.length === 0)
            return
        var to = ahead[ahead.length - 1]
        ahead = ahead.slice(0, -1)
        past = past.concat([place])
        settle(to)
    }

    function up() {
        if (place.kind === "archive" && place.inner !== "") {
            bringUp = [place.inner]
            var cut = place.inner.lastIndexOf("/")
            go(inside(cut < 0 ? "" : place.inner.slice(0, cut)))
        } else if (place.kind === "folder" || place.kind === "archive") {
            var parent = fylz.parentOf(place.path)
            if (parent !== place.path) {
                bringUp = [place.path]
                go({ kind: "folder", path: parent })
            }
        } else {
            back()
        }
    }

    function search(text) {
        if (text.trim() === "") {
            if (place.kind === "search") {
                var base = past.length > 0 ? past[past.length - 1] : { kind: "folder", path: place.path }
                past = past.slice(0, -1)
                settle(base)
            }
            return
        }
        go({ kind: "search", path: place.path, query: text.trim() })
    }

    function setView(name) {
        view = name
        fylz.setSetting("view", name)
    }
    function sortBy(key) {
        var descending = rows.sort === key ? !rows.descending : key === "modified" || key === "size"
        rows.setOrder(key, descending)
        fylz.setSetting("sort", key)
        fylz.setSetting("descending", descending)
    }

    function focusRows() { list.forceActiveFocus() }
    function openDrawer() { drawer.shown = true }

    // --- opening ---------------------------------------------------------------------------------

    function openRow(row) {
        var item = rows.get(row)
        if (item.path !== undefined)
            openItem(item)
    }

    function openItem(item) {
        if (place.kind === "trash") {
            toast.offer(qsTr("Put it back to open it."), qsTr("Put back"), function() { restore([item.path]) })
            return
        }
        if (inArchive) {
            if (item.folder)
                go(inside(item.path))
            else
                lookInside(item)
            return
        }
        if (item.folder) {
            go({ kind: "folder", path: item.path })
            return
        }
        if (item.broken) {
            toast.say(qsTr("This link leads nowhere: what it pointed to is gone."), true)
            return
        }
        // The name says archive for most; a wrong or missing name is caught by looking.
        fylz.call({ op: "describe", path: item.path }, function(answer) {
            if (answer.error) {
                toast.say(words(answer.error), true)
                return
            }
            var kind = answer.ok.class
            if (kind === "archive")
                openArchive(item.path)
            else if (kind === "image" || kind === "text" || kind === "audio" || kind === "video"
                     || (kind === "pdf" && fylz.hasPdf))
                look(answer.ok)
            else
                openOutside(item.path)
        })
    }

    function look(item) {
        var beside = []
        if (!inArchive) {
            for (var i = 0; i < rows.count && i < 5000; ++i) {
                var row = rows.get(i)
                if (!row.folder && row.class === item.class)
                    beside.push(row.path)
            }
        }
        preview.open(item, beside)
    }

    function lookAtSelection() {
        var items = rows.selectedItems()
        if (items.length !== 1 || place.kind === "trash")
            return
        if (inArchive && !items[0].folder)
            lookInside(items[0])
        else if (!inArchive && !items[0].folder)
            look(items[0])
    }

    function openArchive(path) {
        fylz.call({ op: "archive_open", path: path, password: passwords[path] || "" }, function(answer) {
            if (answer.error) {
                toast.say(words(answer.error), true)
                return
            }
            go({ kind: "archive", path: path, id: answer.ok.id, inner: "", encrypted: answer.ok.encrypted })
            if (answer.ok.truncated)
                toast.say(qsTr("This archive is very large. The first 200,000 entries are shown."))
        })
    }

    // One file out of an archive, into a private folder, to look at.
    function lookInside(item) {
        var folder = fylz.previewFolder()
        if (folder === "") {
            toast.say(qsTr("There is no room to unpack this for a look."), true)
            return
        }
        unpack([item.path], folder, "look")
    }

    function openOutside(path) {
        if (fylz.platform === "ubuntu-touch") {
            handOver.open(path)
        } else if (!fylz.openWithSystem(path)) {
            toast.say(qsTr("No app on this computer opens this file."), true)
        }
    }

    // --- doing -----------------------------------------------------------------------------------

    function carry(cut) {
        var paths = rows.selectedPaths()
        if (paths.length === 0 || place.kind === "archive" || place.kind === "trash")
            return
        fylz.copy(paths, cut)
        carried = { paths: paths, cut: cut }
        rows.clearSelection()
    }

    function paste() {
        if (!canWrite)
            return
        var board = fylz.clipboard
        if (board.paths !== undefined) {
            bring(board.paths, board.cut, place.path)
        } else if (carried.paths.length > 0) {
            bring(carried.paths, carried.cut, place.path)
        }
    }

    // Copies or moves into a folder, asking once when names are taken.
    function bring(paths, cut, folder) {
        var request = { op: "transfer", sources: paths, folder: folder, mode: cut ? "move" : "copy", conflict: "both" }
        fylz.call({ op: "conflicts", sources: paths, folder: folder }, function(answer) {
            if (answer.error) {
                toast.say(words(answer.error), true)
            } else if (answer.ok.names.length === 0) {
                sendOff(request)
            } else {
                conflictSheet.ask(request, answer.ok.names)
            }
        })
    }

    // Files dropped on a folder: from another window they are copied, from this one moved.
    function drop(event, folder) {
        var paths = fylz.pathsOf(event.urls).filter(function(path) {
            return path !== folder && fylz.parentOf(path) !== folder
        })
        if (paths.length === 0)
            return
        event.accept(dragging ? Qt.MoveAction : Qt.CopyAction)
        bring(paths, dragging, folder)
    }

    function sendOff(request) {
        if (request.mode === "move")
            fylz.clearClipboard()
        carried = { paths: [], cut: false }
        jobs.start(request)
    }

    function trashSelected() {
        if (place.kind === "trash")
            purgeSheet.ask(rows.selectedPaths())
        else if (!inArchive && rows.selectedCount > 0)
            jobs.start({ op: "trash", paths: rows.selectedPaths() })
    }

    function restore(paths) {
        jobs.start({ op: "restore", paths: paths, volumes: fylz.trashVolumes() })
    }

    function renameSelected() {
        var items = rows.selectedItems()
        if (items.length === 1 && !inArchive && place.kind !== "trash")
            renameSheet.ask(items[0])
    }

    function packSelected() {
        if (rows.selectedCount > 0 && !inArchive && place.kind !== "trash")
            packSheet.ask(rows.selectedItems())
    }

    // `why` is "look" for a preview and "" for a real extraction.
    function unpack(only, folder, why, password) {
        var archive = place.kind === "archive" ? place.path : rows.selectedPaths()[0]
        unpackFrom(archive, only, folder, why, password)
    }
    function unpackFrom(archive, only, folder, why, password) {
        jobs.start({
            op: "extract", archive: archive, only: only, folder: folder, why: why,
            password: password || passwords[archive] || "", free: fylz.freeSpace(folder)
        })
    }
    function unpackHere() {
        if (inArchive)
            unpack(rows.selectedPaths(), fylz.parentOf(place.path), "")
        else
            rows.selectedPaths().forEach(function(path) { unpackFrom(path, [], fylz.parentOf(path), "") })
    }

    function describeSelected() {
        var items = rows.selectedItems()
        if (items.length > 0)
            infoSheet.ask(items)
        else if (place.kind === "folder")
            fylz.call({ op: "describe", path: place.path }, function(answer) {
                if (answer.ok)
                    infoSheet.ask([answer.ok])
            })
    }

    // --- words -----------------------------------------------------------------------------------

    function count(n, one, many) { return n === 1 ? one : many.arg(n) }

    function working(op, mode) {
        switch (op) {
        case "transfer": return mode === "move" ? qsTr("Moving") : qsTr("Copying")
        case "trash": return qsTr("Moving to %1").arg(theTrash)
        case "restore": return qsTr("Putting back")
        case "extract": return qsTr("Unpacking")
        case "compress": return qsTr("Packing")
        case "measure": return qsTr("Counting")
        default: return qsTr("Deleting")
        }
    }

    function words(error) {
        var name = error.path ? fylz.nameOf(error.path) : ""
        switch (error.code) {
        case "not_found": return name ? qsTr("%1 is no longer there.").arg(name) : qsTr("This is no longer there.")
        case "exists": return qsTr("There is already something called %1.").arg(name)
        case "denied": return name ? qsTr("You don't have permission to change or read %1.").arg(name) : qsTr("You don't have permission for this.")
        case "no_space": return qsTr("There isn't enough free space.")
        case "read_only": return qsTr("This place can only be read.")
        case "into_itself": return qsTr("A folder can't go into itself.")
        case "invalid_name": return qsTr("This name can't be used: %1.").arg(error.detail)
        case "changed": return qsTr("%1 changed on the way, so the original was kept.").arg(name)
        case "unsupported": return error.detail && error.detail.indexOf("ncrypt") >= 0
                                 ? qsTr("Fylz can't open this kind of password protection.")
                                 : qsTr("Fylz can't open %1.").arg(name || qsTr("this"))
        case "damaged": return qsTr("%1 is damaged.").arg(name || qsTr("This file"))
        case "needs_password": return qsTr("This needs a password.")
        case "wrong_password": return qsTr("That password is not right.")
        case "unsafe": return qsTr("This archive tries to write outside its folder, so nothing was unpacked.")
        case "cancelled": return qsTr("Stopped.")
        default: return name ? qsTr("%1: %2").arg(name).arg(error.detail) : error.detail
        }
    }

    Connections {
        target: jobs
        function onFinished(id, request, result, error) { win.ended(request, result, error) }
    }

    function ended(request, result, error) {
        var landed = result.landed || []
        var failed = result.failed || []
        if (request.op === "measure") {
            infoSheet.measured(result)
            return
        }
        if (error.code !== undefined) {
            if (request.op === "extract" && (error.code === "needs_password" || error.code === "wrong_password")) {
                passwords[request.archive] = undefined
                passwordSheet.ask(request, error.code === "wrong_password")
                return
            }
            toast.say(words(error), error.code !== "cancelled")
            return
        }
        if (request.op === "extract" && request.why === "look") {
            fylz.call({ op: "describe", path: landed[0] }, function(answer) {
                if (answer.ok)
                    preview.open(answer.ok, [])
            })
            return
        }

        // Point at what is new, when it is here to be seen.
        var here = landed.filter(function(path) { return place.kind === "folder" && fylz.parentOf(path) === place.path })
        rows.refresh()
        if (here.length > 0 && request.op !== "trash")
            showNew(here)

        if (failed.length > 0) {
            var stopped = failed[0].code === "cancelled"
            var text = words(failed[0])
            if (failed.length > 1 && !stopped)
                text = qsTr("%1 And %2 more had a problem.").arg(text).arg(failed.length - 1)
            if (request.op === "trash" && !stopped)
                deleteSheet.ask(failed.map(function(f) { return f.path }), words(failed[0]))
            else
                toast.say(text, !stopped)
            return
        }
        switch (request.op) {
        case "transfer":
            if (landed.length > 0)
                toast.say(request.mode === "move" ? count(landed.length, qsTr("Moved"), qsTr("%1 items moved"))
                                                  : count(landed.length, qsTr("Copied"), qsTr("%1 items copied")))
            else
                toast.say(qsTr("Nothing to do: everything was there already."))
            break
        case "trash":
            var said = count(request.paths.length, qsTr("Moved to %1").arg(theTrash), qsTr("%2 items moved to %1").arg(theTrash))
            if (landed.length > 0 && fylz.hasTrashView)
                toast.offer(said, qsTr("Undo"), function() { win.restore(landed) })
            else
                toast.say(said)
            break
        case "restore":
            toast.say(count(landed.length, qsTr("Put back"), qsTr("%1 items put back")))
            break
        case "extract":
            toast.say(result.skipped > 0 ? qsTr("Unpacked. %1 links or special files were left out.").arg(result.skipped)
                                         : count(result.files, qsTr("Unpacked"), qsTr("%1 files unpacked")))
            break
        case "compress":
            toast.say(qsTr("Made %1").arg(fylz.nameOf(landed[0])))
            break
        }
    }

    function showNew(paths) {
        rows.selectPaths(paths)
        bringUp = paths
        settleTimer.restart()
    }
    Timer { id: settleTimer; interval: 350; onTriggered: win.revealNew() }
    function revealNew() {
        if (bringUp.length === 0)
            return
        var row = rows.rowOf(bringUp[0])
        if (row >= 0)
            list.reveal(row)
        bringUp = []
    }

    Connections {
        target: rows
        function onOpened() {
            if (win.bringUp.length > 0 && rows.rowOf(win.bringUp[0]) >= 0) {
                rows.selectPaths(win.touch ? [] : win.bringUp)
                win.revealNew()
            } else {
                win.bringUp = []
                list.toTop()
            }
        }
    }

    // --- the window ------------------------------------------------------------------------------

    Item {
        id: stage
        anchors.fill: parent
        focus: true
        // The other buttons of a mouse.
        MouseArea {
            anchors.fill: parent
            acceptedButtons: Qt.BackButton | Qt.ForwardButton
            onClicked: function(mouse) { mouse.button === Qt.BackButton ? win.back() : win.forward() }
            z: 20
        }

        Sidebar {
            id: side
            visible: win.wide
            width: win.wide ? 232 * Theme.dp : 0
            height: parent.height
            onChosen: function(place) { win.visit(place) }
        }

        Item {
            id: main
            anchors.left: side.right
            anchors.right: parent.right
            height: parent.height

            Header {
                id: header
                width: parent.width
                z: 2
                onMenuWanted: function(x, y) { win.placeMenu(x, y) }
            }

            Rows {
                id: list
                anchors.top: header.bottom
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.bottom: parent.bottom
                focus: true
                onActivated: function(row) { win.openRow(row) }
                onMenuWanted: function(row, x, y) { row < 0 ? win.placeMenu(x, y) : win.itemMenu(x, y) }
            }

            // Nothing to show, and why.
            Column {
                anchors.centerIn: list
                anchors.verticalCenterOffset: -48 * Theme.dp
                width: Math.min(parent.width - 64 * Theme.dp, 340 * Theme.dp)
                spacing: 12 * Theme.dp
                visible: !rows.loading && rows.count === 0
                Glyph {
                    anchors.horizontalCenter: parent.horizontalCenter
                    name: win.place.kind === "trash" ? "trash" : win.place.kind === "search" ? "search" : "folder"
                    color: win.place.kind === "folder" || win.place.kind === "archive" ? Theme.field : Theme.faint
                    width: 56 * Theme.dp
                    height: width
                    weight: 1
                }
                Label {
                    width: parent.width
                    horizontalAlignment: Text.AlignHCenter
                    wrapMode: Text.Wrap
                    color: Theme.quiet
                    text: rows.error.code !== undefined ? win.words(rows.error)
                        : win.place.kind === "trash" ? qsTr("The trash is empty")
                        : win.place.kind === "search" ? qsTr("Nothing found") : qsTr("Nothing here yet")
                }
            }

            DropArea {
                anchors.fill: list
                enabled: win.canWrite
                keys: ["text/uri-list"]
                onDropped: function(event) { win.drop(event, win.place.path) }
                Rectangle {
                    anchors.fill: parent
                    anchors.margins: 10 * Theme.dp
                    radius: 24 * Theme.dp
                    color: Theme.chosen
                    visible: parent.containsDrag && !win.dragging
                }
            }

            SelectionBar {
                id: selection
                anchors.horizontalCenter: parent.horizontalCenter
                y: parent.height - height - 20 * Theme.dp
                shown: rows.selectedCount > 0 && (win.touch || rows.selectedCount > 1 || win.inArchive || win.place.kind === "trash")
                lead: win.touch && win.width < 480 * Theme.dp ? rows.selectedCount
                    : win.count(rows.selectedCount, qsTr("1 selected"), qsTr("%1 selected"))
                onDismissed: { rows.clearSelection(); win.focusRows() }
                readonly property bool plain: win.place.kind === "folder" || win.place.kind === "search"
                readonly property bool single: rows.selectedCount === 1
                actions: [
                    { glyph: "undo", label: qsTr("Put back"), when: win.place.kind === "trash", action: function() { win.restore(rows.selectedPaths()) } },
                    { glyph: "unpack", label: qsTr("Unpack"), when: win.inArchive, action: win.unpackHere },
                    { glyph: "copy", label: qsTr("Copy"), when: plain, action: function() { win.carry(false) } },
                    { glyph: "move", label: qsTr("Move"), when: plain, action: function() { win.carry(true) } },
                    { glyph: "rename", label: qsTr("Rename"), when: plain && single, action: win.renameSelected },
                    { glyph: "pack", label: qsTr("Pack"), when: plain && !single, action: win.packSelected },
                    { glyph: "trash", label: win.place.kind === "trash" ? qsTr("Delete for good") : qsTr("Move to %1").arg(win.theTrash), when: !win.inArchive, action: win.trashSelected },
                    { glyph: "more", label: qsTr("More"), when: plain, action: function() {
                        var at = selection.mapToItem(win.contentItem, selection.width, 0)
                        win.itemMenu(at.x, at.y)
                    } }
                ]
            }

            SelectionBar {
                id: carrying
                anchors.horizontalCenter: parent.horizontalCenter
                y: parent.height - height - 20 * Theme.dp
                shown: win.carried.paths.length > 0 && rows.selectedCount === 0 && win.canWrite
                lead: win.carried.cut ? win.count(win.carried.paths.length, qsTr("1 to move"), qsTr("%1 to move"))
                                      : win.count(win.carried.paths.length, qsTr("1 copied"), qsTr("%1 copied"))
                onDismissed: { win.carried = { paths: [], cut: false }; win.focusRows() }
                say: win.carried.cut ? qsTr("Move here") : qsTr("Copy here")
                onSaid: win.bring(win.carried.paths, win.carried.cut, win.place.path)
            }

            Toast {
                id: toast
                anchors.horizontalCenter: parent.horizontalCenter
                width: Math.min(parent.width - 32 * Theme.dp, 520 * Theme.dp)
                anchors.bottom: parent.bottom
                anchors.bottomMargin: (selection.shown || carrying.shown ? 88 : 20) * Theme.dp + win.keyboard
                z: 25
            }
        }

        // The places of a narrow window.
        Item {
            id: drawer
            property bool shown: false
            anchors.fill: parent
            visible: shade.opacity > 0
            z: 28
            Rectangle {
                id: shade
                anchors.fill: parent
                color: Theme.scrim
                opacity: drawer.shown && !win.wide ? 1 : 0
                Behavior on opacity { NumberAnimation { duration: Theme.calm } }
                MouseArea { anchors.fill: parent; onClicked: drawer.shown = false }
            }
            Sidebar {
                width: Math.min(parent.width - 56 * Theme.dp, 300 * Theme.dp)
                height: parent.height
                x: drawer.shown ? 0 : -width
                Behavior on x { NumberAnimation { duration: Theme.calm; easing.type: Easing.OutCubic } }
                onChosen: function(place) { drawer.shown = false; win.visit(place) }
            }
        }

        Preview { id: preview }
        Popup { id: menu }
        Sheets {
            id: sheets
            anchors.fill: parent
            z: 50
        }
        Loader {
            id: handOver
            anchors.fill: parent
            z: 60
            active: fylz.platform === "ubuntu-touch"
            source: "HandOver.qml"
            function open(path) {
                if (item)
                    item.open(path)
                else
                    toast.say(qsTr("No app on this phone opens this file."), true)
            }
        }
    }

    readonly property var conflictSheet: sheets.conflict
    readonly property var renameSheet: sheets.rename
    readonly property var newSheet: sheets.fresh
    readonly property var packSheet: sheets.pack
    readonly property var passwordSheet: sheets.password
    readonly property var deleteSheet: sheets.erase
    readonly property var purgeSheet: sheets.purge
    readonly property var infoSheet: sheets.info
    readonly property bool asking: sheets.open || menu.shown || preview.shown

    function visit(place) {
        if (place.icon !== "trash")
            go({ kind: "folder", path: place.path })
        else if (fylz.hasTrashView)
            go({ kind: "trash" })
        else
            fylz.openSystemTrash()
    }

    // --- menus and keys --------------------------------------------------------------------------

    readonly property string ctrl: fylz.platform === "macos" ? "\u2318" : "Ctrl+"

    function itemMenu(x, y) {
        var items = rows.selectedItems()
        if (items.length === 0)
            return
        var one = items.length === 1
        var file = one && !items[0].folder
        if (place.kind === "trash") {
            menu.open(x, y, [
                { text: qsTr("Put back"), glyph: "undo", action: function() { restore(rows.selectedPaths()) } },
                null,
                { text: qsTr("Delete for good\u2026"), glyph: "trash", danger: true, action: trashSelected }
            ])
            return
        }
        if (inArchive) {
            menu.open(x, y, [
                { text: qsTr("Open"), glyph: "open", when: one, action: function() { openItem(items[0]) } },
                { text: qsTr("Unpack beside the archive"), glyph: "unpack", action: unpackHere }
            ])
            return
        }
        var archives = items.every(function(i) { return i.class === "archive" })
        menu.open(x, y, [
            { text: qsTr("Open"), glyph: one && items[0].folder ? "folder" : "open", when: one, action: function() { openItem(items[0]) } },
            { text: qsTr("Preview"), glyph: "eye", hint: qsTr("Space"), when: file, action: lookAtSelection },
            { text: qsTr("Open in another app"), glyph: "open", when: file, action: function() { openOutside(items[0].path) } },
            { text: qsTr("Show in its folder"), glyph: "folder", when: one && place.kind === "search", action: function() {
                bringUp = [items[0].path]
                go({ kind: "folder", path: fylz.parentOf(items[0].path) })
            } },
            null,
            { text: qsTr("Copy"), glyph: "copy", hint: ctrl + "C", action: function() { carry(false) } },
            { text: qsTr("Cut"), glyph: "move", hint: ctrl + "X", action: function() { carry(true) } },
            { text: qsTr("Rename\u2026"), glyph: "rename", hint: "F2", when: one, action: renameSelected },
            null,
            { text: qsTr("Unpack here"), glyph: "unpack", when: archives, action: unpackHere },
            { text: qsTr("Pack\u2026"), glyph: "pack", action: packSelected },
            { text: qsTr("Details"), glyph: "info", action: describeSelected },
            null,
            { text: qsTr("Move to %1").arg(win.theTrash), glyph: "trash", hint: "Del", danger: true, action: trashSelected }
        ])
    }

    function placeMenu(x, y) {
        var folder = place.kind === "folder"
        var pasteable = fylz.clipboard.paths !== undefined || carried.paths.length > 0
        menu.open(x, y, [
            { text: qsTr("New folder\u2026"), glyph: "folder", when: folder, action: function() { newSheet.ask(true) } },
            { text: qsTr("New text file\u2026"), glyph: "text", when: folder, action: function() { newSheet.ask(false) } },
            { text: qsTr("Paste"), glyph: "check", hint: ctrl + "V", when: folder && pasteable, action: paste },
            { text: qsTr("Unpack everything"), glyph: "unpack", when: inArchive, action: function() {
                unpackFrom(place.path, [], fylz.parentOf(place.path), "")
            } },
            { text: qsTr("Empty the trash\u2026"), glyph: "trash", danger: true, when: place.kind === "trash", enabled: rows.count > 0, action: function() { purgeSheet.ask([]) } },
            null,
            { text: qsTr("Select all"), glyph: "check", hint: ctrl + "A", enabled: rows.count > 0, action: function() { rows.selectAll() } },
            { text: qsTr("Details"), glyph: "info", when: folder, action: function() { rows.clearSelection(); describeSelected() } },
            null,
            { text: qsTr("By name"), when: folder || inArchive, checked: rows.sort === "name", action: function() { sortBy("name") } },
            { text: qsTr("By date"), when: folder || inArchive, checked: rows.sort === "modified", action: function() { sortBy("modified") } },
            { text: qsTr("By size"), when: folder || inArchive, checked: rows.sort === "size", action: function() { sortBy("size") } },
            { text: qsTr("By kind"), when: folder || inArchive, checked: rows.sort === "kind", action: function() { sortBy("kind") } },
            null,
            { text: qsTr("Hidden files"), when: folder, checked: rows.hidden, hint: rows.hidden ? "" : ctrl + "H", action: toggleHidden },
            { text: Theme.dark ? qsTr("Light colours") : qsTr("Dark colours"), action: function() {
                Theme.mode = Theme.dark ? "light" : "dark"
                fylz.setSetting("theme", Theme.mode)
            } }
        ])
    }

    function toggleHidden() {
        rows.hidden = !rows.hidden
        fylz.setSetting("hidden", rows.hidden)
    }

    Key { sequences: [StandardKey.Copy]; onActivated: win.carry(false) }
    Key { sequences: [StandardKey.Cut]; onActivated: win.carry(true) }
    Key { sequences: [StandardKey.Paste]; onActivated: win.paste() }
    Key { sequences: [StandardKey.SelectAll]; onActivated: rows.selectAll() }
    Key { sequences: ["Del", "Ctrl+Backspace"]; onActivated: win.trashSelected() }
    Key { sequence: "F2"; onActivated: win.renameSelected() }
    Key { sequence: "F5"; onActivated: rows.refresh() }
    Key { sequence: "Space"; onActivated: win.lookAtSelection() }
    Key { sequence: "Ctrl+Shift+N"; onActivated: if (win.canWrite) win.newSheet.ask(true) }
    Key { sequence: "Ctrl+H"; onActivated: win.toggleHidden() }
    Key { sequence: "Ctrl+I"; onActivated: win.describeSelected() }
    Key { sequences: [StandardKey.Find]; onActivated: header.startSearch() }
    Key { sequences: ["Backspace", "Alt+Up", "Ctrl+Up"]; onActivated: win.up() }
    Key { sequences: ["Alt+Left", "Ctrl+["]; onActivated: win.back() }
    Key { sequences: ["Alt+Right", "Ctrl+]"]; onActivated: win.forward() }
    Key { sequence: "Escape"; onActivated: rows.selectedCount > 0 ? rows.clearSelection() : header.stopSearch() }
    Shortcut { sequences: [StandardKey.Quit]; onActivated: Qt.quit() }
    Shortcut { sequences: [StandardKey.Close]; onActivated: win.close() }
}
