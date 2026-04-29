@rem
@rem Copyright 2015 the original author or authors.
@rem
@rem Licensed under the Apache License, Version 2.0 (the "License");
@rem you may not use this file except in compliance with the License.
@rem You may obtain a copy of the License at
@rem
@rem      https://www.apache.org/licenses/LICENSE-2.0
@rem
@rem Unless required by applicable law or agreed to in writing, software
@rem distributed under the License is distributed on an "AS IS" BASIS,
@rem WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
@rem See the License for the specific language governing permissions and
@rem limitations under the License.
@rem

@if "%DEBUG%"=="" @echo off
@setlocal enableextensions enabledelayedexpansion

set LOCAL_PROPERTY_FILE=%~dp0local.properties
if exist "%LOCAL_PROPERTY_FILE%" (
    for /f "delims=" %%a in ('findstr /i "sdk.dir" "%LOCAL_PROPERTY_FILE%"') do set %%a
)

if "%JAVA_HOME%"=="" (
    for /f "tokens=3" %%A in ('reg query "HKEY_LOCAL_MACHINE\Software\JavaSoft\Java Runtime Environment" /v CurrentVersion 2^>nul') do set JavaVer=%%A
    if "!JavaVer!"=="" goto NoJava
    for /f "tokens=3" %%A in ('reg query "HKEY_LOCAL_MACHINE\Software\JavaSoft\Java Runtime Environment\!JavaVer!" /v JavaHome 2^>nul') do set "JAVA_HOME=%%A"
)

if "%JAVA_HOME%"=="" (
    echo.
    echo Error: JAVA_HOME not found in your environment.
    echo Please set the JAVA_HOME variable in your environment to match the
    echo location of your Java installation.
    echo.
    goto fail
)

setlocal enabledelayedexpansion

set DIRNAME=%~dp0
if "%DIRNAME%"=="" set DIRNAME=.
set APP_BASE_NAME=%~n0
set APP_HOME=%DIRNAME%..

set WRAPPER_JAR=%APP_HOME%\gradle\wrapper\gradle-wrapper.jar
set WRAPPER_PROPERTIES=%APP_HOME%\gradle\wrapper\gradle-wrapper.properties

if not exist "%WRAPPER_JAR%" (
    echo.
    echo Error: gradle-wrapper.jar not found in %WRAPPER_JAR%
    echo.
    goto fail
)

for /f "usebackq delims=" %%F in ("%WRAPPER_PROPERTIES%") do (
    if "%%F" not match "^#.*" (
        for /f "tokens=1,* delims==" %%A in ("%%F") do (
            if "%%A"=="distributionUrl" set DISTRIBUTION_URL=%%B
        )
    )
)

java -cp "%WRAPPER_JAR%" org.gradle.wrapper.GradleWrapperMain %*
if %ERRORLEVEL% equ 0 goto mainEnd

:fail
exit /b 1

:mainEnd
if "%OS%"=="Windows_NT" endlocal

endlocal & exit /b %ERRORLEVEL%