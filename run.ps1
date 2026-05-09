# Script de ejecucion - descarga Maven si no esta instalado y corre el proyecto

$MAVEN_VERSION = "3.9.9"
$INSTALL_DIR   = "$env:USERPROFILE\.m2\wrapper"
$MAVEN_HOME    = "$INSTALL_DIR\apache-maven-$MAVEN_VERSION"
$MVN           = "$MAVEN_HOME\bin\mvn.cmd"

if (-not (Test-Path $MVN)) {
    Write-Host "Apache Maven no encontrado. Descargando version $MAVEN_VERSION..." -ForegroundColor Cyan
    $url = "https://dlcdn.apache.org/maven/maven-3/$MAVEN_VERSION/binaries/apache-maven-$MAVEN_VERSION-bin.zip"
    $zip = "$env:TEMP\apache-maven-$MAVEN_VERSION.zip"

    New-Item -ItemType Directory -Path $INSTALL_DIR -Force | Out-Null
    Write-Host "Descargando desde $url ..."
    Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing
    Write-Host "Extrayendo..."
    Expand-Archive -Path $zip -DestinationPath $INSTALL_DIR -Force
    Remove-Item $zip -Force
    Write-Host "Maven instalado en $MAVEN_HOME" -ForegroundColor Green
}

Write-Host ""
Write-Host "=== Compilando y ejecutando ETL ===" -ForegroundColor Yellow
& $MVN "-f" "pom.xml" "spring-boot:run"
