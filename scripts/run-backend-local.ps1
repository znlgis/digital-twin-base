# 本机（Windows）启动 RuoYi 后端的本地脚本。
# 作用：把上传目录、日志目录、GIS 数据根目录统一指向项目数据区，
#       不再回落到盘根（D:\ruoyi、D:\home、D:\data）或容器默认路径。
# 用法（在仓库根目录）：
#   pwsh -File scripts/run-backend-local.ps1                 # 前台启动，默认读取 ruoyi/ruoyi-admin/target/ruoyi-admin.jar
#   pwsh -File scripts/run-backend-local.ps1 -Background     # 后台启动，日志见 LOG_PATH 下的 sys-info.log
# 可选参数：-DataRoot <目录>（默认 D:\work\data\gis\web）、-Port <端口>（默认 8080）、-ExtraArgs 透传 Spring 参数
param(
    [string]$DataRoot = 'D:\work\data\gis\web',
    [int]$Port = 8080,
    [string]$Jar = '',
    [switch]$Background,
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$ExtraArgs
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $Jar) { $Jar = Join-Path $repoRoot 'ruoyi\ruoyi-admin\target\ruoyi-admin.jar' }
if (-not (Test-Path -LiteralPath $Jar -PathType Leaf)) {
    throw "找不到后端 jar：$Jar 。请先执行 mvn -o -q -pl ruoyi-admin -am package -DskipTests（或在 IDE 里自行启动并手动设置下面三个路径变量）。"
}

# 1) 运行时目录：全部指向项目数据区 D:\work\data\gis\web 下的对应子目录
$runtimeRoot = [IO.Path]::GetFullPath($DataRoot)
$uploadRoot = Join-Path $runtimeRoot 'ruoyi\uploadPath'
$logRoot = Join-Path $runtimeRoot 'home\ruoyi\logs'
$gisDataRoot = Join-Path $runtimeRoot 'data'
foreach ($d in $uploadRoot, $logRoot, $gisDataRoot) {
    if (-not (Test-Path -LiteralPath $d)) { New-Item -ItemType Directory -Path $d -Force | Out-Null }
}
# 2) 环境变量：Spring 占位符 RUOYI_PROFILE / LOG_PATH / GIS_DATA_ROOT 读取
$env:RUOYI_PROFILE = $uploadRoot
$env:LOG_PATH = $logRoot
$env:GIS_DATA_ROOT = $gisDataRoot

# 3) 工具链：优先用 D:\work\tools 下的 JDK17，不存在时再用当前 JAVA_HOME / PATH 中的 java
$toolsJdk = 'D:\work\tools\jdk-17.0.21.1+2'
if (Test-Path -LiteralPath (Join-Path $toolsJdk 'bin\java.exe')) {
    $env:JAVA_HOME = $toolsJdk
}
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { 'java' }

# 4) -Dgis.data.root 供 TaskDispatcher 等用 System.getProperty 读的代码使用，必须与 GIS_DATA_ROOT 保持一致
$jvmArgs = @("-Dgis.data.root=$gisDataRoot", '-Dfile.encoding=UTF-8', '-Duser.timezone=Asia/Shanghai', '-Xms256m', '-Xmx1024m')
$appArgs = @("--server.port=$Port", '--spring.profiles.active=druid') + $ExtraArgs

Write-Host "[run-backend-local] jar      = $Jar"
Write-Host "[run-backend-local] upload   = $env:RUOYI_PROFILE"
Write-Host "[run-backend-local] logs     = $env:LOG_PATH"
Write-Host "[run-backend-local] gis data = $env:GIS_DATA_ROOT"

if ($Background) {
    # 注意：这里不重定向 stdout/stderr，避免子进程继承管道句柄导致调用方 shell 一直等待。
    # 应用日志已由 logback 写到 LOG_PATH（sys-info.log / sys-error.log / sys-user.log）。
    $proc = Start-Process -FilePath $java -ArgumentList ($jvmArgs + @('-jar', $Jar) + $appArgs) -WorkingDirectory $repoRoot -PassThru -WindowStyle Hidden
    "[run-backend-local] started pid=$($proc.Id), logs: $(Join-Path $logRoot 'sys-info.log')"
} else {
    & $java @jvmArgs -jar $Jar @appArgs
}
