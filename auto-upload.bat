@echo off
setlocal EnableExtensions EnableDelayedExpansion
chcp 65001 >nul
cd /d "%~dp0"

REM Caracter de retorno de carro, para redibujar la cuenta regresiva en la misma linea
for /f %%a in ('copy /Z "%~f0" nul') do set "CR=%%a"

REM ============================================================
REM  Auto-Uploader Aura-Line v2  (un archivo por minuto)
REM
REM  Uso:
REM    auto-upload.bat           corre normal
REM    auto-upload.bat --dry     solo muestra que subiria, no toca nada
REM    auto-upload.bat --task    modo Programador de tareas
REM
REM  Nota: nombres de archivo con el caracter ! no estan soportados.
REM ============================================================

REM ---------------- CONFIGURACION ----------------
set "SEGUNDOS_ESPERA=60"
set "RAMA=main"
set "REMOTE=origin"
set "MENSAJE_PREFIX=chore: actualizar"
set "LOG_FILE=%~dp0auto-upload.log"
set "LOCK_FILE=%~dp0.auto-upload.lock"
set "AUTO_GITIGNORE=1"
set "LOOP_MODE=0"
REM Limite de tamano por archivo (50 MB). GitHub rechaza mas de 100 MB.
set "MAX_BYTES=52428800"
REM Lista de bloqueo: rutas que NUNCA se suben (expresiones de findstr, una por /C:)
set BLOQUEO=/C:"\.env$" /C:"\.jks$" /C:"\.keystore$" /C:"google-services\.json$" /C:"local\.properties$" /C:"\.apk$" /C:"\.aab$" /C:"^target/" /C:"/target/" /C:"\.cxx/" /C:"^build/" /C:"/build/" /C:"\.gradle/" /C:"auto-upload\.log" /C:"\.auto-upload\.lock" /C:"^session-.*\.md$"
REM -----------------------------------------------

set "NONINTERACTIVE="
set "DRY="
for %%A in (%*) do (
    if /i "%%~A"=="--task" set "NONINTERACTIVE=1"
    if /i "%%~A"=="--dry" set "DRY=1"
)

REM En modo tarea, que git falle rapido si no hay credenciales
if defined NONINTERACTIVE set "GIT_TERMINAL_PROMPT=0"

title Auto-Uploader Aura-Line

REM --- Candado: solo una instancia a la vez
set "CORRIO=0"
( 9>"%LOCK_FILE%" ( set "CORRIO=1" & call :main ) ) 2>nul
if "%CORRIO%"=="0" (
    echo [%DATE% %TIME%] Ya hay otra instancia en ejecucion. Salgo.
    exit /b 0
)
exit /b %RESULT%

REM ================================================
:main
set "RESULT=0"
call :rotar_log
call :log "===== INICIO ====="
echo.
echo ========================================
echo   Auto-Uploader Aura-Line v2
echo   Un archivo cada %SEGUNDOS_ESPERA%s  -  Rama: %REMOTE%/%RAMA%
if defined DRY echo   Modo: DRY-RUN, no sube nada
if defined NONINTERACTIVE echo   Modo: TASK SCHEDULER, no interactivo
echo ========================================
echo.

REM --- 1. Git instalado
where git >nul 2>&1
if errorlevel 1 (
    call :log "[ERROR] Git no instalado o no esta en PATH."
    set "RESULT=1" & goto :main_fin
)

REM --- 2. Es un repo
git rev-parse --is-inside-work-tree >nul 2>&1
if errorlevel 1 (
    call :log "[ERROR] Esta carpeta no es un repositorio git."
    set "RESULT=1" & goto :main_fin
)

REM --- 3. Remoto configurado
git remote get-url %REMOTE% >nul 2>&1
if errorlevel 1 (
    call :log "[ERROR] Remoto %REMOTE% no configurado."
    set "RESULT=1" & goto :main_fin
)

REM --- 4. Identidad de git (sin esto los commits fallan)
set "GUSER="
set "GMAIL="
for /f "delims=" %%N in ('git config user.name 2^>nul') do set "GUSER=%%N"
for /f "delims=" %%N in ('git config user.email 2^>nul') do set "GMAIL=%%N"
if not defined GUSER (
    call :log "[ERROR] Falta git config user.name y user.email."
    set "RESULT=1" & goto :main_fin
)
if not defined GMAIL (
    call :log "[ERROR] Falta git config user.name y user.email."
    set "RESULT=1" & goto :main_fin
)

REM --- 5. Debes estar en la rama configurada (se hace push de esa rama)
set "RAMA_ACTUAL="
for /f "delims=" %%B in ('git rev-parse --abbrev-ref HEAD 2^>nul') do set "RAMA_ACTUAL=%%B"
if /i not "!RAMA_ACTUAL!"=="%RAMA%" (
    call :log "[ERROR] Estas en la rama !RAMA_ACTUAL! y el script sube %RAMA%. Cambia de rama o ajusta RAMA."
    set "RESULT=1" & goto :main_fin
)

REM --- 6. Sin rebase o merge a medias
set "EN_CURSO="
for %%S in (rebase-merge rebase-apply MERGE_HEAD) do if exist ".git\%%S" set "EN_CURSO=%%S"
if defined EN_CURSO (
    call :log "[ERROR] Hay una operacion git a medias: !EN_CURSO!. Resuelvela a mano antes de continuar."
    set "RESULT=1" & goto :main_fin
)

REM --- 7. Credential helper
set "CREDHELPER="
for /f "delims=" %%C in ('git config --get credential.helper 2^>nul') do set "CREDHELPER=%%C"
if not defined CREDHELPER (
    call :log "[AVISO] credential.helper no configurado. Configura una vez: git config --global credential.helper manager"
    if not defined NONINTERACTIVE (
        choice /C SN /M "Continuar de todos modos"
        if errorlevel 2 ( set "RESULT=1" & goto :main_fin )
    )
)

if defined DRY goto :preparado

REM --- 8. Remoto alcanzable (si no, no acumulamos commits locales)
git fetch %REMOTE% %RAMA% >nul 2>&1
if errorlevel 1 (
    call :log "[ERROR] No se pudo contactar al remoto: sin red o sin credenciales. Se reintenta en la proxima ejecucion."
    set "RESULT=1" & goto :main_fin
)
set "ATRAS=0"
for /f %%N in ('git rev-list --count HEAD..%REMOTE%/%RAMA% 2^>nul') do set "ATRAS=%%N"
if not "!ATRAS!"=="0" call :log "[AVISO] El remoto va !ATRAS! commit-s adelante. Se integrara con pull --rebase al subir."

REM --- 9. Desmarcar cualquier cosa en staging y preparar .gitignore
git reset -q >nul 2>&1
if "%AUTO_GITIGNORE%"=="1" call :ensure_gitignore

:preparado

:LOOP_START
set "ABORTAR="
call :procesar_lote
if defined ABORTAR ( set "RESULT=1" & goto :main_fin )
if defined DRY goto :main_fin
if "%LOOP_MODE%"=="1" (
    call :log "[LOOP] Re-escaneo en %SEGUNDOS_ESPERA%s..."
    call :esperar %SEGUNDOS_ESPERA% "Re-escaneo en"
    goto :LOOP_START
)

:main_fin
call :log "===== FIN ====="
echo.
echo Completado. Log: %LOG_FILE%
if not defined NONINTERACTIVE pause
exit /b %RESULT%

REM ================================================
:procesar_lote
set "RAW=%TEMP%\auraline_raw_%RANDOM%%RANDOM%.txt"
set "LIST=%TEMP%\auraline_list_%RANDOM%%RANDOM%.txt"
set "BLK=%TEMP%\auraline_blk_%RANDOM%%RANDOM%.txt"

REM modificados + borrados + nuevos no ignorados (una sola vez cada uno)
git -c core.quotepath=false ls-files -m -o --exclude-standard > "%RAW%" 2>nul
findstr /V /R /I %BLOQUEO% "%RAW%" > "%LIST%" 2>nul

set /a RAWN=0
set /a TOTAL=0
for /f %%N in ('find /c /v "" ^< "%RAW%"') do set /a RAWN=%%N
for /f %%N in ('find /c /v "" ^< "%LIST%"') do set /a TOTAL=%%N
set /a OMITIDOS=RAWN-TOTAL
if !OMITIDOS! GTR 0 call :log "[BLOQUEO] !OMITIDOS! archivo-s omitidos por la lista de bloqueo."

if defined DRY if !OMITIDOS! GTR 0 (
    findstr /R /I %BLOQUEO% "%RAW%" > "%BLK%" 2>nul
    for /f "usebackq delims=" %%B in ("%BLK%") do call :log "   [BLOQUEADO] %%B"
)

if !TOTAL!==0 (
    call :log "Sin archivos pendientes."
    call :limpiar
    exit /b 0
)

set /a MINUTOS=TOTAL*SEGUNDOS_ESPERA/60
call :log "Pendientes: !TOTAL!  -  tiempo estimado ~!MINUTOS! min"

if defined DRY (
    for /f "usebackq delims=" %%F in ("%LIST%") do call :log "   [SUBIRIA] %%F"
    call :limpiar
    exit /b 0
)

set /a COUNT=0
for /f "usebackq delims=" %%F in ("%LIST%") do (
    if not defined ABORTAR if not "%%F"=="" (
        set /a COUNT+=1
        call :log "[!COUNT!/!TOTAL!] %%F"
        call :subir_archivo "%%F"
        if not defined ABORTAR if !COUNT! LSS !TOTAL! (
            call :log "   esperando %SEGUNDOS_ESPERA%s..."
            call :esperar %SEGUNDOS_ESPERA% "Siguiente archivo en"
        )
    )
)

call :limpiar
exit /b 0

:limpiar
del "%RAW%" >nul 2>&1
del "%LIST%" >nul 2>&1
del "%BLK%" >nul 2>&1
exit /b 0

REM ================================================
:subir_archivo
set "ARCHIVO=%~1"
set "WP=!ARCHIVO:/=\!"

REM Limite de tamano (solo si el archivo existe; los borrados no tienen tamano)
if exist "!WP!" (
    set "SZ=0"
    for %%S in ("!WP!") do set "SZ=%%~zS"
    set "GRANDE=0"
    if not "!SZ:~9,1!"=="" ( set "GRANDE=1" ) else if !SZ! GTR %MAX_BYTES% set "GRANDE=1"
    if "!GRANDE!"=="1" (
        call :log "   [OMITIDO] supera el limite de tamano configurado."
        exit /b 0
    )
)

git add -A -- "%ARCHIVO%" >nul 2>&1
if errorlevel 1 (
    call :log "   [ERROR] git add fallo."
    exit /b 1
)

git diff --cached --quiet -- "%ARCHIVO%" >nul 2>&1
if not errorlevel 1 (
    call :log "   [SKIP] sin cambios reales."
    exit /b 0
)

git commit -m "%MENSAJE_PREFIX% %ARCHIVO%" >nul 2>&1
if errorlevel 1 (
    git reset -q -- "%ARCHIVO%" >nul 2>&1
    call :log "   [ERROR] git commit fallo."
    exit /b 1
)
call :log "   commit OK."

git push %REMOTE% %RAMA% >>"%LOG_FILE%" 2>&1
if not errorlevel 1 (
    call :log "   push OK."
    exit /b 0
)

call :log "   [RETRY] push fallo. Integrando cambios del remoto..."
call :esperar 5 "Reintentando en"
git pull --rebase --autostash %REMOTE% %RAMA% >>"%LOG_FILE%" 2>&1
if errorlevel 1 (
    git rebase --abort >nul 2>&1
    call :log "   [ERROR] pull --rebase fallo: conflicto o sin red. Detengo la ejecucion. Revisa git status y git stash list."
    set "ABORTAR=1"
    exit /b 1
)

git push %REMOTE% %RAMA% >>"%LOG_FILE%" 2>&1
if errorlevel 1 (
    call :log "   [ERROR] push fallo tras el rebase. Detengo la ejecucion."
    set "ABORTAR=1"
    exit /b 1
)
call :log "   push OK, tras rebase."
exit /b 0

REM ================================================
:ensure_gitignore
if not exist ".gitignore" type nul > ".gitignore"
call :add_ignore "build_err.txt"
call :add_ignore "session-*.md"
call :add_ignore "auto-upload.log"
call :add_ignore "auto-upload.log.old"
call :add_ignore ".auto-upload.lock"
exit /b 0

:add_ignore
findstr /x /L /c:"%~1" ".gitignore" >nul 2>&1
if errorlevel 1 (
    if not defined GI_SEP (
        >>".gitignore" echo.
        set "GI_SEP=1"
    )
    >>".gitignore" echo %~1
    call :log "[INFO] .gitignore += %~1"
)
exit /b 0

REM ================================================
:rotar_log
if exist "%LOG_FILE%" for %%L in ("%LOG_FILE%") do if %%~zL GTR 1000000 move /y "%LOG_FILE%" "%LOG_FILE%.old" >nul
exit /b 0

:esperar
REM Uso: call :esperar SEGUNDOS "Etiqueta"
REM En pantalla muestra una cuenta regresiva en la misma linea.
REM En modo tarea espera en silencio, porque no hay consola.
set /a "_N=%~1"
set "_ETQ=%~2"
if not defined _ETQ set "_ETQ=Esperando"
if defined NONINTERACTIVE (
    set /a "_P=_N+1"
    ping -n !_P! 127.0.0.1 >nul
    exit /b 0
)
:esperar_loop
if !_N! LEQ 0 goto :esperar_fin
<nul set /p "=!_ETQ! !_N!s   !CR!"
ping -n 2 127.0.0.1 >nul
set /a "_N-=1"
goto :esperar_loop
:esperar_fin
<nul set /p "=                                                  !CR!"
exit /b 0

:log
set "MSG=%~1"
echo [%DATE% %TIME%] !MSG!
>>"%LOG_FILE%" echo [%DATE% %TIME%] !MSG!
exit /b 0
