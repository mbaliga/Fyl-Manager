import QtQuick 2.15

// A key that works on the rows: not while something is asked, shown or typed.
Shortcut {
    enabled: !win.asking && !header.searchField.input.activeFocus
}
