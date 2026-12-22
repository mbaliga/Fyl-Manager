import QtQuick 2.15
import QtMultimedia
import "."

// Sound and video (Qt 6). The controls are Transport.qml, shared with the other version.
Item {
    id: media

    Video {
        id: film
        anchors.fill: parent
        anchors.margins: preview.kind === "video" ? 0 : 40 * Theme.dp
        anchors.bottomMargin: 88 * Theme.dp
        visible: preview.kind === "video"
        source: fylz.urlOf(preview.item.path)
        fillMode: VideoOutput.PreserveAspectFit
        Component.onCompleted: play()
    }

    Transport {
        anchors.fill: parent
        playing: film.playbackState === MediaPlayer.PlayingState
        failed: film.error !== MediaPlayer.NoError
        duration: film.duration
        position: film.position
        onToggled: playing ? film.pause() : film.play()
        onSought: function(at) { film.position = at }
    }
}
