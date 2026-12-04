; Registra QBIT Browser como navegador en Windows, para que aparezca en
; Configuracion > Aplicaciones > Aplicaciones predeterminadas. La persona lo elige ahi:
; Windows no deja que una app se ponga sola como predeterminada.
!define QB_KEY "Software\Clients\StartMenuInternet\QBIT Browser"
!define QB_EXE "$INSTDIR\${APP_EXECUTABLE_FILENAME}"

!macro customInstall
  WriteRegStr SHCTX "${QB_KEY}" "" "QBIT Browser"
  WriteRegStr SHCTX "${QB_KEY}\DefaultIcon" "" "${QB_EXE},0"
  WriteRegStr SHCTX "${QB_KEY}\shell\open\command" "" '"${QB_EXE}"'
  WriteRegStr SHCTX "${QB_KEY}\Capabilities" "ApplicationName" "QBIT Browser"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities" "ApplicationIcon" "${QB_EXE},0"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities" "ApplicationDescription" "Navegador de QBIT con extensiones de Chrome y la IA de QBIT."
  WriteRegStr SHCTX "${QB_KEY}\Capabilities\StartMenu" "StartMenuInternet" "QBIT Browser"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities\URLAssociations" "http" "QBITBrowserURL"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities\URLAssociations" "https" "QBITBrowserURL"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities\FileAssociations" ".htm" "QBITBrowserHTML"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities\FileAssociations" ".html" "QBITBrowserHTML"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities\FileAssociations" ".shtml" "QBITBrowserHTML"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities\FileAssociations" ".xhtml" "QBITBrowserHTML"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities\FileAssociations" ".pdf" "QBITBrowserPDF"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities\FileAssociations" ".svg" "QBITBrowserHTML"
  WriteRegStr SHCTX "${QB_KEY}\Capabilities\FileAssociations" ".webp" "QBITBrowserHTML"
  WriteRegStr SHCTX "Software\RegisteredApplications" "QBIT Browser" "${QB_KEY}\Capabilities"

  WriteRegStr SHCTX "Software\Classes\QBITBrowserURL" "" "Enlace de QBIT Browser"
  WriteRegStr SHCTX "Software\Classes\QBITBrowserURL" "URL Protocol" ""
  WriteRegStr SHCTX "Software\Classes\QBITBrowserURL\DefaultIcon" "" "${QB_EXE},0"
  WriteRegStr SHCTX "Software\Classes\QBITBrowserURL\shell\open\command" "" '"${QB_EXE}" --single-argument %1'
  WriteRegStr SHCTX "Software\Classes\QBITBrowserHTML" "" "Documento HTML de QBIT Browser"
  WriteRegStr SHCTX "Software\Classes\QBITBrowserHTML\DefaultIcon" "" "${QB_EXE},0"
  WriteRegStr SHCTX "Software\Classes\QBITBrowserHTML\shell\open\command" "" '"${QB_EXE}" --single-argument %1'
  WriteRegStr SHCTX "Software\Classes\QBITBrowserPDF" "" "Documento PDF de QBIT Browser"
  WriteRegStr SHCTX "Software\Classes\QBITBrowserPDF\DefaultIcon" "" "${QB_EXE},0"
  WriteRegStr SHCTX "Software\Classes\QBITBrowserPDF\shell\open\command" "" '"${QB_EXE}" --single-argument %1'
  ; Avisa al Explorador que cambiaron las asociaciones.
  System::Call 'shell32::SHChangeNotify(i 0x08000000, i 0, p 0, p 0)'
!macroend

!macro customUnInstall
  DeleteRegKey SHCTX "${QB_KEY}"
  DeleteRegValue SHCTX "Software\RegisteredApplications" "QBIT Browser"
  DeleteRegKey SHCTX "Software\Classes\QBITBrowserURL"
  DeleteRegKey SHCTX "Software\Classes\QBITBrowserHTML"
  DeleteRegKey SHCTX "Software\Classes\QBITBrowserPDF"
  System::Call 'shell32::SHChangeNotify(i 0x08000000, i 0, p 0, p 0)'
!macroend
