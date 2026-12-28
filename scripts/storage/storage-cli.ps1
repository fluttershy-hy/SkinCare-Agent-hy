param([ValidateSet('migrate','index','status')][string]$Command = 'status', [string]$H2File = 'data/skincare.mv.db')
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '../..')
try {
    & mvn -q '-DskipTests' compile dependency:build-classpath '-Dmdep.outputFile=target/storage-classpath.txt'
    if ($LASTEXITCODE -ne 0) { throw 'Maven 编译失败' }
    $cp = 'target/classes;' + (Get-Content target/storage-classpath.txt -Raw).Trim()
    switch ($Command) {
        'migrate' { & java -Xmx2g -cp $cp com.skincarecopilot.storage.StorageMigrationCli $H2File }
        'index' { & java -Xmx4g -cp $cp com.skincarecopilot.knowledge.KnowledgeIndexCli }
        'status' { & java -cp $cp com.skincarecopilot.knowledge.KnowledgeIndexCli status }
    }
    if ($LASTEXITCODE -ne 0) { throw '存储操作失败，请查看上一条错误' }
} finally { Pop-Location }
