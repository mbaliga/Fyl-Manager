import QtQuick 2.15
import Fylz 1.0
import "."

// Every question the app asks.
Item {
    id: sheets

    property alias conflict: conflict
    property alias rename: rename
    property alias fresh: fresh
    property alias pack: pack
    property alias password: password
    property alias erase: erase
    property alias purge: purge
    property alias info: info
    readonly property bool open: conflict.shown || rename.shown || fresh.shown || pack.shown
                                 || password.shown || erase.shown || purge.shown || info.shown

    Sheet {
        id: conflict
        property var request
        function ask(what, names) {
            request = what
            title = names.length === 1 ? qsTr("%1 is there already").arg(names[0])
                                       : qsTr("%1 names are taken").arg(names.length)
            detail = qsTr("Replacing moves the old one to %1.").arg(win.theTrash)
            open()
        }
        function answer(how) {
            var what = request
            close()
            what.conflict = how
            win.sendOff(what)
        }
        buttons: [
            Pill { text: qsTr("Skip"); onClicked: conflict.answer("skip") },
            Pill { text: qsTr("Replace"); onClicked: conflict.answer("replace") },
            Pill { text: qsTr("Keep both"); primary: true; onClicked: conflict.answer("both") }
        ]
    }

    Sheet {
        id: rename
        property var item: ({})
        function ask(what) {
            item = what
            title = qsTr("Rename")
            detail = ""
            newName.text = what.name
            open()
            newName.input.forceActiveFocus()
            // The part people change: everything before the extension.
            var dot = what.folder ? -1 : what.name.lastIndexOf(".")
            newName.input.select(0, dot > 0 ? dot : what.name.length)
        }
        function save() {
            if (newName.text === "")
                return
            fylz.call({ op: "rename", path: item.path, name: newName.text }, function(answer) {
                if (answer.error) {
                    rename.detail = win.words(answer.error)
                    newName.input.forceActiveFocus()
                    return
                }
                rename.close()
                rows.refresh()
                win.showNew([answer.ok.path])
            })
        }
        Field {
            id: newName
            width: parent.width
            hint: qsTr("Name")
            onAccepted: rename.save()
            onEscaped: rename.close()
        }
        buttons: [
            Pill { text: qsTr("Cancel"); onClicked: rename.close() },
            Pill { text: qsTr("Rename"); primary: true; enabled: newName.text !== ""; onClicked: rename.save() }
        ]
    }

    Sheet {
        id: fresh
        property bool folder: true
        function ask(isFolder) {
            folder = isFolder
            title = isFolder ? qsTr("New folder") : qsTr("New text file")
            detail = ""
            freshName.text = isFolder ? "" : qsTr("Notes.txt")
            open()
            freshName.focusAll()
        }
        function save() {
            if (freshName.text === "")
                return
            fylz.call({ op: folder ? "mkdir" : "mkfile", folder: win.place.path, name: freshName.text }, function(answer) {
                if (answer.error) {
                    fresh.detail = win.words(answer.error)
                    freshName.input.forceActiveFocus()
                    return
                }
                fresh.close()
                rows.refresh()
                win.showNew([answer.ok.path])
            })
        }
        Field {
            id: freshName
            width: parent.width
            hint: qsTr("Name")
            onAccepted: fresh.save()
            onEscaped: fresh.close()
        }
        buttons: [
            Pill { text: qsTr("Cancel"); onClicked: fresh.close() },
            Pill { text: qsTr("Create"); primary: true; enabled: freshName.text !== ""; onClicked: fresh.save() }
        ]
    }

    Sheet {
        id: pack
        property var paths: []
        property string folder
        property string format: "zip"
        readonly property bool canLock: format === "zip"
        function ask(items) {
            paths = items.map(function(i) { return i.path })
            folder = fylz.parentOf(paths[0])
            title = items.length === 1 ? qsTr("Pack %1").arg(items[0].name) : qsTr("Pack %1 items").arg(items.length)
            var name = items.length === 1 ? items[0].name : fylz.nameOf(folder)
            var dot = items.length === 1 && !items[0].folder ? name.lastIndexOf(".") : -1
            packName.text = dot > 0 ? name.slice(0, dot) : name
            secret.text = ""
            secret.shown = false
            open()
            packName.focusAll()
        }
        function start() {
            if (packName.text === "")
                return
            var request = { op: "compress", sources: paths, folder: folder, name: packName.text, format: format,
                            password: canLock ? secret.text : "" }
            close()
            jobs.start(request)
        }
        Field {
            id: packName
            width: parent.width
            hint: qsTr("Name")
            onAccepted: pack.start()
            onEscaped: pack.close()
        }
        Choice {
            width: parent.width
            options: [["zip", "ZIP"], ["tar.gz", "TAR.GZ"], ["tar.xz", "TAR.XZ"], ["tar.zst", "TAR.ZST"]]
            value: pack.format
            onChosen: function(value) { pack.format = value }
        }
        Field {
            id: secret
            width: parent.width
            secret: true
            glyph: "lock"
            enabled: pack.canLock
            opacity: enabled ? 1 : 0.35
            hint: pack.canLock ? qsTr("Password, if you want one") : qsTr("Only a ZIP can have a password")
            onAccepted: pack.start()
            onEscaped: pack.close()
        }
        buttons: [
            Pill { text: qsTr("Cancel"); onClicked: pack.close() },
            Pill { text: qsTr("Pack"); primary: true; enabled: packName.text !== ""; onClicked: pack.start() }
        ]
    }

    Sheet {
        id: password
        property var request
        function ask(what, wrong) {
            request = what
            title = wrong ? qsTr("That password is not right") : qsTr("%1 has a password").arg(fylz.nameOf(what.archive))
            word.text = ""
            word.shown = false
            open()
            word.focusAll()
        }
        function unlock() {
            if (word.text === "")
                return
            var what = request
            var given = word.text
            close()
            win.passwords[what.archive] = given
            win.unpackFrom(what.archive, what.only, what.folder, what.why, given)
        }
        Field {
            id: word
            width: parent.width
            secret: true
            glyph: "lock"
            hint: qsTr("Password")
            onAccepted: password.unlock()
            onEscaped: password.close()
        }
        buttons: [
            Pill { text: qsTr("Cancel"); onClicked: password.close() },
            Pill { text: qsTr("Open"); primary: true; enabled: word.text !== ""; onClicked: password.unlock() }
        ]
    }

    // Where the trash would not take something. The one way to delete without it.
    Sheet {
        id: erase
        property var paths: []
        function ask(what, why) {
            paths = what
            title = what.length === 1 ? qsTr("%2 can't go to %1").arg(win.theTrash).arg(fylz.nameOf(what[0]))
                                      : qsTr("%2 items can't go to %1").arg(win.theTrash).arg(what.length)
            detail = why + "\n" + qsTr("You can delete it for good instead. That can't be undone.")
            open()
        }
        buttons: [
            Pill { text: qsTr("Delete for good"); danger: true; onClicked: {
                var paths = erase.paths
                erase.close()
                jobs.start({ op: "delete", paths: paths })
            } },
            Pill { text: qsTr("Keep"); primary: true; onClicked: erase.close() }
        ]
    }

    Sheet {
        id: purge
        property var paths: [] // empty for all of it
        function ask(what) {
            paths = what
            title = what.length === 0 ? qsTr("Empty the trash?")
                  : what.length === 1 ? qsTr("Delete %1 for good?").arg(rows.selectedItems()[0].name)
                  : qsTr("Delete %1 items for good?").arg(what.length)
            detail = qsTr("This can't be undone.")
            open()
        }
        buttons: [
            Pill { text: qsTr("Keep"); onClicked: purge.close() },
            Pill { text: qsTr("Delete"); primary: true; danger: true; onClicked: {
                var paths = purge.paths
                purge.close()
                jobs.start(paths.length === 0 ? { op: "empty_trash", volumes: fylz.trashVolumes() }
                                              : { op: "purge", paths: paths, volumes: fylz.trashVolumes() })
            } }
        ]
    }

    Sheet {
        id: info
        property var lines: []
        property var totals: null
        function ask(items) {
            totals = null
            var one = items.length === 1 ? items[0] : null
            title = one ? one.name : qsTr("%1 items").arg(items.length)
            var list = []
            if (one) {
                list.push([qsTr("Where"), fylz.tidy(fylz.parentOf(one.path))])
                if (one.modified > 0)
                    list.push([qsTr("Changed"), fylz.longDate(one.modified)])
            }
            list.push([qsTr("Free here"), qsTr("%1 of %2").arg(fylz.size(fylz.freeSpace(items[0].path))).arg(fylz.size(fylz.totalSpace(items[0].path)))])
            lines = list
            open()
            jobs.start({ op: "measure", paths: items.map(function(i) { return i.path }) })
            if (one && !one.folder)
                fylz.call({ op: "describe", path: one.path }, function(answer) {
                    if (answer.ok && answer.ok.label)
                        info.lines = [[qsTr("Kind"), answer.ok.label]].concat(info.lines)
                })
        }
        function measured(result) {
            if (result.items !== undefined)
                totals = result
        }
        Repeater {
            model: (info.totals ? [[qsTr("Size"), fylz.size(info.totals.bytes)
                     + (info.totals.items > 1 ? qsTr("  \u00b7  %1 items").arg(info.totals.items) : "")]]
                    : [[qsTr("Size"), "\u2026"]]).concat(info.lines)
            delegate: Item {
                width: parent ? parent.width : 0
                height: Math.max(what.height, value.height)
                Label { id: what; text: modelData[0]; color: Theme.quiet; width: 90 * Theme.dp }
                Label {
                    id: value
                    text: modelData[1]
                    anchors.left: what.right
                    anchors.right: parent.right
                    wrapMode: Text.WrapAnywhere
                    maximumLineCount: 4
                }
            }
        }
        buttons: [
            Pill { text: qsTr("Done"); primary: true; onClicked: info.close() }
        ]
    }
}
