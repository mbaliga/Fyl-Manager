import QtQuick 2.15
import Fylz 1.0
import "."

// One line of text. `secret` hides it and offers an eye.
Rectangle {
    id: field

    property alias text: input.text
    property alias input: input
    property string hint
    property bool secret: false
    property bool shown: false
    property string glyph
    signal accepted()
    signal escaped()

    implicitHeight: 44 * Theme.dp
    radius: height / 2
    color: Theme.field
    border.width: input.activeFocus ? Math.max(1, Math.round(1.5 * Theme.dp)) : 0
    border.color: Theme.accent

    function focusAll() {
        input.forceActiveFocus()
        input.selectAll()
    }

    Glyph {
        id: icon
        visible: field.glyph !== ""
        name: field.glyph
        color: Theme.quiet
        width: 18 * Theme.dp
        height: width
        anchors.left: parent.left
        anchors.leftMargin: 14 * Theme.dp
        anchors.verticalCenter: parent.verticalCenter
    }

    TextInput {
        id: input
        anchors.left: icon.visible ? icon.right : parent.left
        anchors.leftMargin: (icon.visible ? 10 : 18) * Theme.dp
        anchors.right: eye.visible ? eye.left : parent.right
        anchors.rightMargin: (eye.visible ? 4 : 18) * Theme.dp
        anchors.verticalCenter: parent.verticalCenter
        clip: true
        color: Theme.ink
        selectionColor: Theme.accent
        selectedTextColor: Theme.accentInk
        font.pixelSize: Theme.body
        selectByMouse: true
        activeFocusOnTab: true
        echoMode: field.secret && !field.shown ? TextInput.Password : TextInput.Normal
        inputMethodHints: field.secret ? Qt.ImhSensitiveData | Qt.ImhNoPredictiveText | Qt.ImhNoAutoUppercase
                                       : Qt.ImhNoAutoUppercase
        Accessible.role: Accessible.EditableText
        Accessible.name: field.hint
        onAccepted: field.accepted()
        Keys.onEscapePressed: field.escaped()
    }

    Label {
        anchors.fill: input
        verticalAlignment: Text.AlignVCenter
        text: field.hint
        color: Theme.quiet
        visible: input.text === "" && input.preeditText === ""
    }

    IconButton {
        id: eye
        visible: field.secret
        glyph: "eye"
        label: field.shown ? qsTr("Hide") : qsTr("Show")
        color: field.shown ? Theme.accent : Theme.quiet
        activeFocusOnTab: false
        anchors.right: parent.right
        anchors.rightMargin: 2 * Theme.dp
        anchors.verticalCenter: parent.verticalCenter
        onClicked: field.shown = !field.shown
    }
}
