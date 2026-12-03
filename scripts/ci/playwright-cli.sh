#!/usr/bin/env bash
# Executa com.microsoft.playwright.CLI usando os JARs do Playwright já no repositório Maven local (~/.m2),
# evitando baixar org.codehaus.mojo:exec-maven-plugin do Maven Central (sujeito a HTTP 429 no CI).
set -euo pipefail

versao="$(python3 -c 'import xml.etree.ElementTree as ET; r=ET.parse("pom.xml").getroot(); print(r.findtext(".//{http://maven.apache.org/POM/4.0.0}playwright.version"))')"
if [ -z "$versao" ] || [ "$versao" = "None" ]; then
  echo "playwright.version ausente em pom.xml" >&2
  exit 1
fi

base="${HOME}/.m2/repository/com/microsoft/playwright"
jar_pw="${base}/playwright/${versao}/playwright-${versao}.jar"
jar_drv="${base}/driver/${versao}/driver-${versao}.jar"
jar_bnd="${base}/driver-bundle/${versao}/driver-bundle-${versao}.jar"

if [ ! -f "$jar_pw" ] || [ ! -f "$jar_drv" ] || [ ! -f "$jar_bnd" ]; then
  ./mvnw -B -q test-compile
fi

exec java -cp "${jar_pw}:${jar_drv}:${jar_bnd}" com.microsoft.playwright.CLI "$@"
