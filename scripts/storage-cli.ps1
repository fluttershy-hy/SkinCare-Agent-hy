# Keep this script ASCII-only for Windows PowerShell 5.1 encoding compatibility.
param([ValidateSet('migrate','index','status')][string]$Command = 'status', [string]$H2File = 'data/skincare.mv.db')
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    & mvn -q '-DskipTests' compile dependency:build-classpath '-Dmdep.outputFile=target/storage-classpath.txt'
    if ($LASTEXITCODE -ne 0) { throw 'Maven compilation failed. See the error above.' }
    $cp = 'target/classes;' + (Get-Content target/storage-classpath.txt -Raw).Trim()
    switch ($Command) {
        'migrate' { & java -Xmx2g -cp $cp com.skincarecopilot.storage.StorageMigrationCli $H2File }
        'index' { & java -Xmx4g -cp $cp com.skincarecopilot.knowledge.KnowledgeIndexCli }
        'status' { & java -cp $cp com.skincarecopilot.knowledge.KnowledgeIndexCli status }
    }
    if ($LASTEXITCODE -ne 0) { throw 'Storage command failed. See the error above.' }
} finally { Pop-Location }
