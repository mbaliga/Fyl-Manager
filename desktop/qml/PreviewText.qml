import QtQuick 2.15
import "."

Item {
    id: page

    property bool cut: false
    property string problem

    Component.onCompleted: fylz.call({ op: "text", path: preview.item.path, limit: 512 * 1024 }, function(answer) {
        if (answer.error)
            page.problem = win.words(answer.error)
        else if (answer.ok.binary)
            page.problem = qsTr("This file holds no text.")
        else
            edit.text = answer.ok.text
        page.cut = !answer.error && answer.ok.truncated
    })

    Flickable {
        id: scroll
        anchors.fill: parent
        contentWidth: width
        contentHeight: edit.height + 48 * Theme.dp
        clip: true
        boundsBehavior: Flickable.StopAtBounds

        TextEdit {
            id: edit
            x: Math.max(28 * Theme.dp, (scroll.width - width) / 2)
            y: 8 * Theme.dp
            width: Math.min(scroll.width - 56 * Theme.dp, 860 * Theme.dp)
            readOnly: true
            selectByMouse: !win.touch
            textFormat: TextEdit.PlainText
            wrapMode: TextEdit.Wrap
            color: Theme.ink
            selectionColor: Theme.accent
            selectedTextColor: Theme.accentInk
            font.family: Theme.mono
            font.pixelSize: Math.round(13.5 * Theme.dp)
            // The arrows and Escape belong to the preview.
            activeFocusOnPress: !win.touch
            Keys.forwardTo: [preview]
        }
    }
    ScrollMark { flickable: scroll }

    Label {
        visible: page.problem !== ""
        anchors.centerIn: parent
        text: page.problem
        color: Theme.quiet
    }
    Rectangle {
        visible: page.cut
        anchors.bottom: parent.bottom
        anchors.bottomMargin: 16 * Theme.dp
        anchors.horizontalCenter: parent.horizontalCenter
        width: note.implicitWidth + 32 * Theme.dp
        height: 34 * Theme.dp
        radius: height / 2
        color: Theme.field
        Label {
            id: note
            anchors.centerIn: parent
            text: qsTr("The first part of a long file")
            color: Theme.quiet
            font.pixelSize: Theme.small
        }
    }
}
