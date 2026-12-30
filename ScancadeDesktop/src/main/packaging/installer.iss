; The Windows installer, made by "gradlew packageSetup" with Inno Setup (https://jrsoftware.org).
; It installs for this Windows user only, so no administrator is needed. The task passes AppVersion,
; AppImage (the folder createDistributable makes) and Output.
; Where Scancade is installed already, it offers to update, repair or uninstall it. Uninstalling can keep the
; settings or remove everything; "unins000.exe /SILENT /EVERYTHING" does the latter without asking.
; Scancade updates itself with "/SILENT /UPDATING": Setup waits until it is closed, and opens the new one afterwards.

#ifndef AppName
  #define AppName "Scancade"
#endif
#ifndef AppGuid
  #define AppGuid "F85E3273-5321-409B-87AB-8B80859BA716"
#endif
; Up to the first 0.4.0, the installer was of another kind (MSI). Windows knows those by this code.
#ifndef OldCode
  #define OldCode "6F1D3B52-8A7E-4F0C-9D1E-3C5B2A7E9F41"
#endif
; Settings, history and the remembered phone, in the user's own folder. SettingsStore.homeFolder() has the same name.
#ifndef DataFolder
  #define DataFolder ".scancade"
#endif

[Setup]
; Never change AppId: a newer installer finds the older Scancade by it.
AppId={{{#AppGuid}}
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher=Scancade
VersionInfoVersion={#AppVersion}
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
; The same folder as before, so that Windows Firewall doesn't ask again.
DefaultDirName={localappdata}\{#AppName}
DirExistsWarning=no
DisableProgramGroupPage=yes
RestartApplications=no
; Stopped halfway, an update would leave some old and some new files.
AllowCancelDuringInstall=no
UninstallDisplayIcon={app}\Scancade.exe
WizardStyle=modern
SetupIconFile=scancade.ico
WizardSmallImageFile=installer-logo-*.png
WizardImageFile=installer-panel-*.png
Compression=lzma2/max
SolidCompression=yes
OutputDir={#Output}
OutputBaseFilename=Scancade-Windows-Setup-{#AppVersion}

[Messages]
ConfirmUninstall=Remove %1 from this computer now?

[Tasks]
Name: desktopicon; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[InstallDelete]
; Files of an older version that the new one no longer has. The runtime goes first, because HasOlder looks at the
; others. Only the kinds of file Scancade consists of: nothing else in there is Scancade's to delete.
Type: filesandordirs; Name: "{app}\runtime"; Check: HasOlder
Type: files; Name: "{app}\app\*.jar"; Check: HasOlder
Type: files; Name: "{app}\app\*.dll"; Check: HasOlder
Type: files; Name: "{app}\app\*.dll.sha256"; Check: HasOlder

[UninstallDelete]
; Folders that were there before this installation aren't in its list. Those with anything left in them stay.
Type: dirifempty; Name: "{app}\app\resources"
Type: dirifempty; Name: "{app}\app"
Type: dirifempty; Name: "{app}\runtime"
Type: dirifempty; Name: "{app}"

[Files]
Source: "{#AppImage}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\{#AppName}"; Filename: "{app}\Scancade.exe"
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\Scancade.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\Scancade.exe"; Description: "Open {#AppName}"; Flags: nowait postinstall skipifsilent
Filename: "{app}\Scancade.exe"; Flags: nowait; Check: Updating

[Code]
const
  UninstallKey = 'Software\Microsoft\Windows\CurrentVersion\Uninstall\{{#AppGuid}}_is1';
  FirewallKey = 'SYSTEM\CurrentControlSet\Services\SharedAccess\Parameters\FirewallPolicy\FirewallRules';
  { What to do with a Scancade that is here already. }
  Update = 0;
  Repair = 1;
  Remove = 2;

var
  { The version that is here already, empty for none, and the folder it is in. }
  Installed, InstalledIn: String;
  ChoicePage: TWizardPage;
  Choices: array[Update..Remove] of TNewRadioButton;
  FixPage: TInputOptionWizardPage;
  Leaving, RemoveAll: Boolean;

function MsiEnumRelatedProducts(UpgradeCode: String; Reserved, Index: DWORD; ProductCode: String): UINT;
  external 'MsiEnumRelatedProductsW@msi.dll stdcall';

function DataFolder: String;
begin
  Result := ExpandConstant('{%USERPROFILE}\{#DataFolder}');
end;

{ Only a folder with a Scancade in it is tidied up: people can choose any folder. One that Windows knows as Scancade's
  counts even if files are missing, or Repair would leave the broken parts behind. }
function HasOlder: Boolean;
begin
  Result := (FileExists(ExpandConstant('{app}\Scancade.exe')) and FileExists(ExpandConstant('{app}\app\Scancade.cfg'))) or
    ((InstalledIn <> '') and (CompareText(RemoveBackslash(InstalledIn), RemoveBackslash(ExpandConstant('{app}'))) = 0));
end;

{ ---------------------------------------------------------------- closing Scancade }

{ Whether the Scancade in the folder that is being changed is open. A copy somewhere else is no concern. }
function IsOpen: Boolean;
var
  Locator, Service: Variant;
  Path: String;
begin
  Result := False;
  Path := ExpandConstant('{app}\Scancade.exe');
  StringChangeEx(Path, '\', '\\', True);
  StringChangeEx(Path, '''', '\''', True);
  try
    Locator := CreateOleObject('WbemScripting.SWbemLocator');
    Service := Locator.ConnectServer('.', 'root\cimv2');
    Result := Service.ExecQuery('SELECT ProcessId FROM Win32_Process WHERE Name = ''Scancade.exe'' AND ExecutablePath = ''' + Path + '''').Count > 0;
  except
    { If Windows can't say, Setup notices files in use by itself. }
  end;
end;

{ Whether Scancade itself started this, to be updated and opened again. }
function Updating: Boolean;
begin
  Result := Pos('/UPDATING', Uppercase(GetCmdTail)) > 0;
end;

{ Asks until Scancade is closed, rather than closing it: pages may be open in the editor. }
function WaitUntilClosed: Boolean;
var
  Waits: Integer;
begin
  Result := not IsOpen;
  { It is just closing by itself. }
  if Updating then
    for Waits := 1 to 60 do
    begin
      if Result then
        Break;
      Sleep(500);
      Result := not IsOpen;
    end;
  while not Result do
  begin
    if SuppressibleMsgBox('Scancade is open. Save what you are working on and close it, then click Retry.', mbInformation, MB_RETRYCANCEL, IDCANCEL) <> IDRETRY then
      Exit;
    Result := not IsOpen;
  end;
end;

{ ---------------------------------------------------------------- Windows Firewall }

{ How many entries Windows Firewall has for the Scancade in this folder. Windows makes them when it asks whether to
  let Scancade receive; "Cancel" there makes entries that block it, which keep the phone out from then on. }
function FirewallEntries(Folder: String; OnlyBlocking: Boolean): Integer;
var
  Names: TArrayOfString;
  Entry: String;
  I: Integer;
begin
  Result := 0;
  if not RegGetValueNames(HKEY_LOCAL_MACHINE, FirewallKey, Names) then
    Exit;
  for I := 0 to GetArrayLength(Names) - 1 do
    if RegQueryStringValue(HKEY_LOCAL_MACHINE, FirewallKey, Names[I], Entry) then
    begin
      Entry := Lowercase(Entry);
      if (Pos('|app=' + Lowercase(AddBackslash(Folder)) + 'scancade.exe|', Entry) > 0) and (not OnlyBlocking or (Pos('|action=block|', Entry) > 0)) then
        Result := Result + 1;
    end;
end;

{ Only an administrator may change these, so Windows asks for permission. False when that was refused. }
function ForgetFirewallEntries(Folder: String): Boolean;
var
  Answer: Integer;
begin
  Result := FirewallEntries(Folder, False) = 0;
  if Result then
    Exit;
  ShellExec('runas', ExpandConstant('{sys}\netsh.exe'), 'advfirewall firewall delete rule name=all program="' + AddBackslash(Folder) + 'Scancade.exe"', '', SW_HIDE, ewWaitUntilTerminated, Answer);
  Result := FirewallEntries(Folder, False) = 0;
end;

{ ---------------------------------------------------------------- installing }

function Chosen(Choice: Integer): Boolean;
begin
  Result := (ChoicePage <> nil) and Choices[Choice].Checked;
end;

{ -1 when Version is older than the Scancade that is here, 0 when it is the same, 1 when it is newer. }
function Compared(Version: String): Integer;
var
  Here, Other: Int64;
begin
  if StrToVersion(Installed, Here) and StrToVersion(Version, Other) then
    Result := ComparePackedVersion(Other, Here)
  else
    Result := 1;
end;

function Newer: Integer;
begin
  Result := Compared('{#AppVersion}');
end;

{ The button says what it does. }
procedure NameNextButton(Sender: TObject);
begin
  if Chosen(Update) and (Newer < 0) then
    WizardForm.NextButton.Caption := SetupMessage(msgButtonInstall)
  else if Chosen(Update) then
    WizardForm.NextButton.Caption := '&Update'
  else if Chosen(Remove) then
    WizardForm.NextButton.Caption := '&Uninstall'
  else
    WizardForm.NextButton.Caption := SetupMessage(msgButtonNext);
end;

procedure AddChoice(Choice: Integer; Caption, Note: String; var Top: Integer);
var
  Text: TNewStaticText;
begin
  Choices[Choice] := TNewRadioButton.Create(ChoicePage);
  Choices[Choice].Parent := ChoicePage.Surface;
  Choices[Choice].Top := Top;
  Choices[Choice].Width := ChoicePage.SurfaceWidth;
  Choices[Choice].Height := ScaleY(20);
  Choices[Choice].Font.Style := [fsBold];
  Choices[Choice].Caption := Caption;
  Choices[Choice].OnClick := @NameNextButton;
  Text := TNewStaticText.Create(ChoicePage);
  Text.Parent := ChoicePage.Surface;
  Text.AutoSize := False;
  Text.WordWrap := True;
  Text.Left := ScaleX(20);
  Text.Top := Top + ScaleY(22);
  Text.Width := ChoicePage.SurfaceWidth - Text.Left;
  Text.Caption := Note;
  Text.AdjustHeight;
  Top := Text.Top + Text.Height + ScaleY(16);
end;

procedure InitializeWizard;
var
  Top: Integer;
begin
  if not RegQueryStringValue(HKEY_CURRENT_USER, UninstallKey, 'DisplayVersion', Installed) then
    Exit;
  RegQueryStringValue(HKEY_CURRENT_USER, UninstallKey, 'InstallLocation', InstalledIn);

  ChoicePage := CreateCustomPage(wpWelcome, 'Scancade is already installed', 'Version ' + Installed + ' is on this computer. What would you like to do?');
  Top := ScaleY(4);
  if Newer > 0 then
    AddChoice(Update, 'Update to version {#AppVersion}', 'Your settings, history and received scans stay as they are.', Top)
  else if Newer < 0 then
    AddChoice(Update, 'Go back to version {#AppVersion}', 'This installer is older than the Scancade you have. Your settings, history and received scans stay.', Top)
  else
    { Never shown: there is nothing to update. }
    Choices[Update] := TNewRadioButton.Create(ChoicePage);
  if Newer < 0 then
    { Never shown either: an older installer has no files for this version. }
    Choices[Repair] := TNewRadioButton.Create(ChoicePage)
  else
    AddChoice(Repair, 'Repair Scancade', 'If it doesn''t start, or your phone can''t connect: puts all program files and shortcuts back, and can reset the firewall and the settings. Received scans stay.', Top);
  { Uninstalling is left to the version that is here, and those before 0.7.0 always keep the settings. }
  if Compared('0.7.0') > 0 then
    AddChoice(Remove, 'Uninstall Scancade', 'Your settings and history stay. To remove them as well, update first, then uninstall.', Top)
  else
    AddChoice(Remove, 'Uninstall Scancade', 'You can keep your settings, or remove everything.', Top);
  if (Newer < 0) or ((Newer > 0) and FileExists(AddBackslash(InstalledIn) + 'Scancade.exe')) then
    Choices[Update].Checked := True
  else
    Choices[Repair].Checked := True;

  FixPage := CreateInputOptionPage(ChoicePage.ID, 'Repair Scancade', 'What else should be put right?',
    'All program files and shortcuts are put back in any case. Your received scans and the history stay.', False, False);
  FixPage.Add('My phone can''t connect: let Windows Firewall ask again (needs an administrator)');
  FixPage.Add('Start with fresh settings: computer name, folder and remembered phone');
  { Not when nobody is there to answer Windows' question. }
  FixPage.Values[0] := not WizardSilent and (FirewallEntries(InstalledIn, True) > 0);
end;

function ShouldSkipPage(PageID: Integer): Boolean;
begin
  Result := False;
  if ChoicePage <> nil then
    case PageID of
      FixPage.ID: Result := not Chosen(Repair);
      { The shortcuts are the ones chosen the first time, and the button on the page before says what happens next. }
      wpSelectTasks, wpReady: Result := True;
    end;
end;

procedure CurPageChanged(CurPageID: Integer);
begin
  if ChoicePage = nil then
    Exit;
  if CurPageID = ChoicePage.ID then
    NameNextButton(nil)
  else if CurPageID = FixPage.ID then
    WizardForm.NextButton.Caption := '&Repair'
  else if CurPageID = wpFinished then
  begin
    if Chosen(Repair) then
    begin
      WizardForm.FinishedHeadingLabel.Caption := 'Scancade is repaired';
      WizardForm.FinishedLabel.Caption := 'The program files and shortcuts are back in place. The scans you received and the history are as they were.' + #13#10#13#10 + SetupMessage(msgClickFinish);
    end else
      WizardForm.FinishedHeadingLabel.Caption := 'Scancade {#AppVersion} is ready';
  end;
end;

function NextButtonClick(CurPageID: Integer): Boolean;
var
  Uninstaller: String;
  Answer: Integer;
begin
  Result := True;
  if (ChoicePage = nil) or (CurPageID <> ChoicePage.ID) or not Chosen(Remove) then
    Exit;
  { Scancade's own uninstaller asks the rest. }
  Result := False;
  if RegQueryStringValue(HKEY_CURRENT_USER, UninstallKey, 'UninstallString', Uninstaller) and Exec(RemoveQuotes(Uninstaller), '', '', SW_SHOW, ewNoWait, Answer) then
  begin
    Leaving := True;
    WizardForm.Close;
  end else
    MsgBox('The uninstaller of Scancade is missing. Choose Repair first, then uninstall it.', mbError, MB_OK);
end;

procedure CancelButtonClick(CurPageID: Integer; var Cancel, Confirm: Boolean);
begin
  if Leaving then
    Confirm := False;
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Code: String;
  Answer: Integer;
begin
  if not WaitUntilClosed then
  begin
    Result := 'Scancade is still open. Close it, then start the installation again.';
    Exit;
  end;
  { The earlier kind of installer would stay in Settings > Apps, and removing it there would break this one. }
  Code := StringOfChar(' ', 39);
  while MsiEnumRelatedProducts('{{#OldCode}}', 0, 0, Code) = 0 do
  begin
    if not Exec(ExpandConstant('{sys}\msiexec.exe'), '/x ' + Copy(Code, 1, 38) + ' /qn /norestart', '', SW_HIDE, ewWaitUntilTerminated, Answer) or (Answer <> 0) then
    begin
      Result := 'The earlier Scancade could not be removed (error ' + IntToStr(Answer) + '). Remove it in Settings > Apps, then start the installation again. Your settings and received files stay.';
      Exit;
    end;
  end;
end;

procedure CurStepChanged(CurStep: TSetupStep);
begin
  if (CurStep <> ssPostInstall) or not Chosen(Repair) then
    Exit;
  if FixPage.Values[1] then
    DeleteFile(DataFolder + '\settings.properties');
  if FixPage.Values[0] and not ForgetFirewallEntries(ExpandConstant('{app}')) then
    SuppressibleMsgBox('Windows Firewall was not changed, because that needs an administrator''s permission. Everything else is repaired.', mbInformation, MB_OK, IDOK);
end;

{ ---------------------------------------------------------------- uninstalling }

{ The folder with received scans, as the settings have it; empty if they don't say. }
function ScansFolder: String;
var
  Raw: AnsiString;
  Text: String;
  I: Integer;
begin
  Result := '';
  if not LoadStringFromFile(DataFolder + '\settings.properties', Raw) then
    Exit;
  Text := #10 + Utf8Decode(Raw);
  I := Pos(#10 + 'folder=', Text);
  if I = 0 then
    Exit;
  I := I + 8;
  { Java writes a backslash before each backslash and colon. }
  while (I <= Length(Text)) and (Text[I] <> #13) and (Text[I] <> #10) do
  begin
    if (Text[I] = '\') and (I < Length(Text)) then
      I := I + 1;
    Result := Result + Text[I];
    I := I + 1;
  end;
end;

function InitializeUninstall: Boolean;
var
  Place: String;
begin
  Result := WaitUntilClosed;
  RemoveAll := Pos('/EVERYTHING', Uppercase(GetCmdTail)) > 0;
  if not Result or UninstallSilent then
    Exit;
  Place := ScansFolder;
  if (Place <> '') and DirExists(Place) then
    Place := 'The scans you received are your own files. They stay in:' + #13#10 + Place
  else
    Place := 'The scans you received are your own files, so they stay where they are.';
  case TaskDialogMsgBox('Uninstall Scancade', Place, mbInformation, MB_YESNOCANCEL, [
    '&Uninstall, but keep my settings' + #13#10 + 'The settings, your saved signatures, the remembered phone and the history are there again if you install Scancade later.',
    'Remove &everything' + #13#10 + 'Also deletes the settings, your saved signatures, the remembered phone and the history. Windows may ask for permission to remove Scancade from its firewall.'], 0) of
    IDYES: RemoveAll := False;
    IDNO: RemoveAll := True;
  else
    Result := False;
  end;
end;

{ Only what Scancade itself keeps there: somebody may have chosen a folder in it for the scans. }
procedure ForgetSettings;
var
  Scans: String;
begin
  Scans := ScansFolder;
  if Scans <> '' then
  begin
    { Files that were still arriving when Scancade was stopped, and the folder if it was never used. }
    DelTree(AddBackslash(Scans) + '.scancade-*.part', False, True, False);
    if CompareText(ExtractFileName(RemoveBackslash(Scans)), 'Scancade') = 0 then
      RemoveDir(Scans);
  end;
  DelTree(DataFolder + '\editing', True, True, True);
  DelTree(DataFolder + '\native', True, True, True);
  DelTree(DataFolder + '\signatures', True, True, True);
  DelTree(DataFolder + '\updates', True, True, True);
  DelTree(DataFolder + '\*.properties', False, True, False);
  DelTree(DataFolder + '\*.new', False, True, False);
  DeleteFile(DataFolder + '\history.json');
  DeleteFile(DataFolder + '\running.lock');
  DeleteFile(DataFolder + '\show');
  RemoveDir(DataFolder);
end;

{ Parts of Scancade that this installation has no list of, from an earlier one for example. }
procedure RemoveOldParts;
begin
  if FileExists(ExpandConstant('{app}\runtime\release')) then
    DelTree(ExpandConstant('{app}\runtime'), True, True, True);
  DelTree(ExpandConstant('{app}\app\*.jar'), False, True, False);
  DelTree(ExpandConstant('{app}\app\*.dll'), False, True, False);
  DelTree(ExpandConstant('{app}\app\*.dll.sha256'), False, True, False);
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
var
  Left: String;
begin
  if CurUninstallStep = usUninstall then
    RemoveOldParts;
  if (CurUninstallStep <> usPostUninstall) or not RemoveAll then
    Exit;
  Left := '';
  ForgetSettings;
  if DirExists(DataFolder) then
    Left := Left + #13#10#13#10 + 'This folder still has files in it that Scancade didn''t make, or that another program has open:' + #13#10 + DataFolder;
  if not ForgetFirewallEntries(ExpandConstant('{app}')) then
    Left := Left + #13#10#13#10 + 'The entry in Windows Firewall, which needs an administrator''s permission. It does nothing without Scancade.';
  if Left <> '' then
    SuppressibleMsgBox('Scancade is removed, except for this:' + Left, mbInformation, MB_OK, IDOK);
end;
