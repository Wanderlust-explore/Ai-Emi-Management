@rem EMIGuard-Firebase Gradle wrapper launcher for Windows.
@rem NOTE: gradle/wrapper/gradle-wrapper.jar is bootstrapped locally via `gradle wrapper --gradle-version 8.11.1` or Android Studio.
@echo off
setlocal
set DIRNAME=%~dp0
set CLASSPATH=%DIRNAME%gradle\wrapper\gradle-wrapper.jar

if not exist "%CLASSPATH%" (
    echo ERROR: gradle\wrapper\gradle-wrapper.jar not found. 1>&2
    echo Bootstrap with: gradle wrapper --gradle-version 8.11.1 --distribution-type bin 1>&2
    exit /b 1
)

if defined JAVA_HOME (
    set "JAVACMD=%JAVA_HOME%\bin\java.exe"
) else (
    set "JAVACMD=java.exe"
)

"%JAVACMD%" -Xmx64m -Xms64m -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*
