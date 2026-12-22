; Fylz for Windows, built with Inno Setup:
;   iscc /DVersion=0.2.0 /DSource=<folder with fylz.exe and its Qt> /DOut=<folder> desktop\windows\fylz.iss
; Installs for the current user, so it needs no administrator. Not signed: Windows shows its
; "unknown publisher" notice on the first start.

[Setup]
AppId={{B6B0B4C5-6D0B-4B5E-9B57-2C8D2F0E7A11}
AppName=Fylz
AppVersion={#Version}
AppPublisher=A System of Cells
AppPublisherURL=https://github.com/mbaliga/Fyl-Manager
DefaultDirName={autopf}\Fylz
DisableProgramGroupPage=yes
DisableDirPage=auto
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
OutputDir={#Out}
OutputBaseFilename=Fylz-{#Version}-setup-unsigned
SetupIconFile=..\icons\fylz.ico
UninstallDisplayIcon={app}\fylz.exe
Compression=lzma2
SolidCompression=yes
WizardStyle=modern

[Files]
Source: "{#Source}\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

Source: "..\..\LICENSE"; DestDir: "{app}"; DestName: "LICENSE.txt"; Flags: ignoreversion
Source: "..\..\THIRD_PARTY_NOTICES.md"; DestDir: "{app}"; DestName: "THIRD_PARTY_NOTICES.txt"; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\Fylz"; Filename: "{app}\fylz.exe"

[Registry]
; "Open with" for folders and archives; nothing is made the default.
Root: HKA; Subkey: "Software\Classes\Applications\fylz.exe\shell\open\command"; ValueType: string; ValueData: """{app}\fylz.exe"" ""%1"""; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\Directory\shell\Fylz"; ValueType: string; ValueData: "Open in Fylz"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\Directory\shell\Fylz"; ValueType: string; ValueName: "Icon"; ValueData: "{app}\fylz.exe"
Root: HKA; Subkey: "Software\Classes\Directory\shell\Fylz\command"; ValueType: string; ValueData: """{app}\fylz.exe"" ""%1"""

[Run]
Filename: "{app}\fylz.exe"; Description: "Start Fylz"; Flags: nowait postinstall skipifsilent
