import QtQuick 2.15
import "."

ListView {
    id: pages

    readonly property int count_: fylz.pdfPages(preview.item.path)

    model: count_
    clip: true
    spacing: 14 * Theme.dp
    bottomMargin: 24 * Theme.dp
    cacheBuffer: height
    boundsBehavior: Flickable.StopAtBounds

    delegate: Item {
        width: pages.width
        height: sheet.height
        Rectangle {
            id: sheet
            anchors.horizontalCenter: parent.horizontalCenter
            width: Math.min(parent.width - 32 * Theme.dp, 860 * Theme.dp)
            height: picture.status === Image.Ready ? picture.height : width * 1.414
            color: "white"
            border.width: 1
            border.color: Theme.field
            Image {
                id: picture
                width: parent.width
                height: implicitWidth > 0 ? width * implicitHeight / implicitWidth : 0
                asynchronous: true
                sourceSize.width: Math.round(width * 1.5)
                source: fylz.pdfPage(preview.item.path, index)
            }
        }
    }

    PreviewNone {
        parent: pages
        anchors.fill: parent
        visible: pages.count_ <= 0
    }
    ScrollMark { flickable: pages; parent: pages }
}
