import QtQuick 2.15
import Lomiri.Components 1.3
import Lomiri.Content 1.3

// Ubuntu Touch: files go to other apps through the Content Hub, which shows the apps that take them.
Item {
    id: hand

    property string path
    property var transfer: null

    visible: false

    function open(file) {
        path = file
        fylz.call({ op: "describe", path: file }, function(answer) {
            var kind = answer.ok ? answer.ok.class : "other"
            picker.contentType = kind === "image" ? ContentType.Pictures
                               : kind === "video" ? ContentType.Videos
                               : kind === "audio" ? ContentType.Music
                               : kind === "pdf" || kind === "text" || kind === "document" ? ContentType.Documents
                               : ContentType.All
            hand.visible = true
        })
    }

    Rectangle {
        anchors.fill: parent
        color: theme.palette.normal.background
    }

    ContentPeerPicker {
        id: picker
        anchors.fill: parent
        visible: hand.visible
        showTitle: true
        handler: ContentHandler.Destination
        onPeerSelected: {
            hand.transfer = peer.request()
            hand.transfer.items = [item.createObject(hand, { url: "file://" + encodeURI(hand.path) })]
            hand.transfer.state = ContentTransfer.Charged
            hand.visible = false
        }
        onCancelPressed: hand.visible = false
    }

    Component {
        id: item
        ContentItem {}
    }
}
