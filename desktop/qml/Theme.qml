pragma Singleton
import QtQuick 2.15

// Colours, sizes and motion. The colours are the Android app's (ui/theme/FylzTheme.kt).
QtObject {
    // One density-independent pixel. Ubuntu Touch says how large its screen draws; elsewhere Qt
    // scales by itself.
    readonly property real dp: fylz.scale

    property string mode: fylz.setting("theme", "system")
    readonly property bool dark: mode === "dark" || (mode === "system" && fylz.systemDark)

    readonly property color ground: dark ? "#0e1110" : "#fdfefd"
    readonly property color pane: dark ? "#141816" : "#f5f7f5"
    readonly property color raised: dark ? "#1f2422" : "#ffffff"
    readonly property color field: dark ? "#2a302d" : "#edf0ed"
    readonly property color ink: dark ? "#e8ece9" : "#151a17"
    readonly property color quiet: dark ? "#98a19c" : "#626b66"
    readonly property color faint: dark ? "#5d6661" : "#9aa39e"
    readonly property color accent: dark ? "#9bd3b3" : "#315f49"
    readonly property color accentInk: dark ? "#0c2318" : "#ffffff"
    readonly property color danger: dark ? "#ffb4a8" : "#a63a2a"
    readonly property color folder: dark ? "#7fb698" : "#4f8469"
    readonly property color hover: dark ? "#10ffffff" : "#0a102018"
    readonly property color press: dark ? "#1effffff" : "#16102018"
    readonly property color chosen: dark ? "#2a9bd3b3" : "#1c315f49"
    readonly property color scrim: dark ? "#a0000000" : "#50101814"
    readonly property color shadow: dark ? "#60000000" : "#22101814"

    readonly property int title: Math.round(24 * dp)
    readonly property int body: Math.round(14.5 * dp)
    readonly property int small: Math.round(12.5 * dp)

    readonly property int quick: 120
    readonly property int calm: 220

    // The clipped, monospaced look of code.
    readonly property string mono: Qt.platform.os === "windows" ? "Consolas"
                                 : Qt.platform.os === "osx" ? "Menlo" : "monospace"
}
