; The app before this one was an MSI in the same folder: uninstalled later, it would take this one's
; Summa.exe with it. So it has to go first; its data stays, and this app opens it.
!define OLD_SUMMA "{6F0C2C8E-3A57-4D0B-9C1E-5B8D2F4A7E31}"

!macro NSIS_HOOK_PREINSTALL
  Push $0
  Push $1
  System::Call 'msi::MsiEnumRelatedProducts(t "${OLD_SUMMA}", i 0, i 0, t .r0) i .r1'
  ${If} $1 = 0
    MessageBox MB_OK|MB_ICONEXCLAMATION "Primer desinstal·la la Summa anterior des de Configuració > Aplicacions de Windows. Les teves dades es queden on són i aquesta les obrirà." /SD IDOK
    Abort
  ${EndIf}
  Pop $1
  Pop $0
!macroend
