; Instalador de Repromedia. Se instala solo para el usuario, sin permisos de administrador.
#ifndef Version
  #define Version "0.0.0"
#endif

[Setup]
AppId={{6B1C5B0E-6E1F-4E0B-9C8E-3D8B6C0F7A21}
AppName=Repromedia
AppVersion={#Version}
AppVerName=Repromedia {#Version}
AppPublisher=Bernardo Funes
AppPublisherURL=https://github.com/ultramilcar/Repromedia
VersionInfoVersion={#Version}
VersionInfoDescription=Instalador de Repromedia
PrivilegesRequired=lowest
DefaultDirName={localappdata}\Programs\Repromedia
DisableDirPage=yes
DisableProgramGroupPage=yes
DisableReadyPage=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
OutputDir=..\salida
OutputBaseFilename=Repromedia-Instalador
SetupIconFile=..\recursos\app.ico
WizardStyle=modern
WizardSmallImageFile=..\recursos\instalador.bmp
UninstallDisplayIcon={app}\Repromedia.exe
UninstallDisplayName=Repromedia
Compression=lzma2/max
SolidCompression=yes
CloseApplications=yes
CloseApplicationsFilter=Repromedia.exe
RestartApplications=no
ChangesAssociations=yes

[Languages]
Name: "es"; MessagesFile: "compiler:Languages\Spanish.isl"

[Tasks]
Name: "escritorio"; Description: "Crear un icono en el escritorio"

[Files]
Source: "..\dist\Repromedia.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "..\dist\motores\*"; DestDir: "{app}\motores"; Flags: ignoreversion
Source: "..\licencias\*"; DestDir: "{app}\licencias"; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\Repromedia"; Filename: "{app}\Repromedia.exe"; AppUserModelID: "BernardoFunes.Repromedia"
Name: "{autodesktop}\Repromedia"; Filename: "{app}\Repromedia.exe"; AppUserModelID: "BernardoFunes.Repromedia"; Tasks: escritorio

[Run]
Filename: "{app}\Repromedia.exe"; Parameters: "--registrar"; Flags: waituntilterminated; StatusMsg: "Registrando los formatos de video, audio e imagen..."
Filename: "{app}\Repromedia.exe"; Parameters: "--predeterminado"; Description: "Abrir Repromedia y elegirlo como programa predeterminado"; Flags: nowait postinstall skipifsilent
Filename: "{app}\Repromedia.exe"; Flags: nowait; Check: EsActualizacion

[UninstallRun]
Filename: "{app}\Repromedia.exe"; Parameters: "--desregistrar"; Flags: waituntilterminated; RunOnceId: "Desregistrar"

[Code]
function EsActualizacion: Boolean;
var
  I: Integer;
begin
  Result := False;
  for I := 1 to ParamCount do
    if CompareText(ParamStr(I), '/ACTUALIZAR') = 0 then
      Result := True;
end;
