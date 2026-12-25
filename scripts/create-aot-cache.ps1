$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot "aot-common.ps1")

$mavenArguments = @("--batch-mode", "--no-transfer-progress", "-DskipTests", "package")
& mvn @mavenArguments
if ($LASTEXITCODE -ne 0) {
  throw "Maven exited with code $LASTEXITCODE"
}

$jar = "target/nlipse.jar"
$metadata = "target/nlipse.aot.meta"
foreach ($old in "target/nlipse.aot", $metadata) {
  if (Test-Path -LiteralPath $old) {
    Remove-Item -LiteralPath $old -Force
  }
}
$javaArguments = @(
  "-Djava.awt.headless=true",
  "-XX:+UseCompactObjectHeaders",
  "-XX:AOTCacheOutput=target/nlipse.aot",
  "-cp", $jar,
  "nlipse.app.AotTrainer"
)
& java @javaArguments
if ($LASTEXITCODE -ne 0) {
  throw "AOT training exited with code $LASTEXITCODE"
}
# A JVM that cannot write the cache still exits with 0, and may leave a part of one.
# In this mode it starts only with a cache that it can use.
$checkArguments = @(
  "-XX:+UseCompactObjectHeaders",
  "-XX:AOTMode=on",
  "-XX:AOTCache=target/nlipse.aot",
  "-cp", $jar,
  "--version"
)
& java @checkArguments
if ($LASTEXITCODE -ne 0) {
  throw "The JVM has made no usable AOT cache"
}
Write-AotMetadata -JarPath $jar -MetadataPath $metadata

Write-Host "Created target/nlipse.aot and target/nlipse.aot.meta"
