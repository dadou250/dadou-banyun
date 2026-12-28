# 大豆的物资搬运助手：一键编译
# 所有下载的东西都放在这个文件夹里（.jdk 和 .gradle-home），不装进系统。不想要了，整个文件夹删掉就行。
$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }
$root = Split-Path $PSScriptRoot -Parent
Set-Location -LiteralPath $root

$logFile = Join-Path $root 'build-log.txt'
$log = New-Object System.IO.StreamWriter($logFile, $false, (New-Object System.Text.UTF8Encoding $true))
$log.AutoFlush = $true

function Say($text, $color = 'White') {
    Write-Host $text -ForegroundColor $color
    $log.WriteLine($text)
}

function Stop-Here($text) {
    Say $text Red
    Say '=== 编译没成功'
    $log.Close()
    exit 1
}

function Test-Jdk25($dir) {
    if (-not (Test-Path -LiteralPath "$dir\bin\javac.exe") -or -not (Test-Path -LiteralPath "$dir\release")) { return $false }
    $line = Get-Content -LiteralPath "$dir\release" | Where-Object { $_ -match '^JAVA_VERSION="25' } | Select-Object -First 1
    return [bool]$line
}

function Find-Jdk {
    $dirs = @()
    if ($env:JAVA_HOME) { $dirs += $env:JAVA_HOME }
    foreach ($parent in @("$root\.jdk", "$env:ProgramFiles\Eclipse Adoptium", "$env:ProgramFiles\Java", "$env:ProgramFiles\Microsoft", "$env:ProgramFiles\Zulu")) {
        if (Test-Path -LiteralPath $parent) { $dirs += @(Get-ChildItem -LiteralPath $parent -Directory | ForEach-Object { $_.FullName }) }
    }
    foreach ($d in $dirs) { if (Test-Jdk25 $d) { return $d } }
    return $null
}

# 便携版 JDK 25：从 Eclipse Temurin 官方下载，对过校验码才用
function Get-Jdk {
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    $info = Invoke-RestMethod -UseBasicParsing 'https://api.adoptium.net/v3/assets/latest/25/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse'
    $package = @($info)[0].binary.package
    $size = [math]::Round($package.size / 1MB)
    Say "没找到 JDK 25，下载一份便携版：$($package.name)（$size MB）" Yellow
    New-Item -ItemType Directory -Force -Path "$root\.jdk" | Out-Null
    $zip = "$root\.jdk\jdk.zip"
    $curl = "$env:SystemRoot\System32\curl.exe"
    if (Test-Path -LiteralPath $curl) {
        & $curl -L --fail --retry 3 -o $zip $package.link
        if ($LASTEXITCODE -ne 0) { Stop-Here 'JDK 25 下载失败，检查一下网络，再双击一次。' }
    } else {
        $ProgressPreference = 'SilentlyContinue'
        Invoke-WebRequest -UseBasicParsing $package.link -OutFile $zip
    }
    if ((Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash -ne $package.checksum) {
        Remove-Item -LiteralPath $zip
        Stop-Here '下载的 JDK 校验没通过，已经删掉。再双击一次重新下载。'
    }
    Say '正在解压 JDK'
    $tar = "$env:SystemRoot\System32\tar.exe"
    if (Test-Path -LiteralPath $tar) {
        & $tar -xf $zip -C "$root\.jdk"
        if ($LASTEXITCODE -ne 0) { Stop-Here 'JDK 解压失败，再双击一次。' }
    } else {
        Expand-Archive -LiteralPath $zip -DestinationPath "$root\.jdk" -Force
    }
    Remove-Item -LiteralPath $zip
}

try {
    Say ''
    Say '  大豆的物资搬运助手  一键编译' Yellow
    Say '  第一次要下载几百 MB 的东西，请耐心等，不要关窗口。'
    Say ''

    if ($root -match '[^\x00-\x7F]') {
        Stop-Here '这个文件夹的路径里有中文，编译工具会出错。请把整个文件夹搬到纯英文的路径，比如 D:\dadou ，再双击一次。'
    }

    $jdk = Find-Jdk
    if (-not $jdk) {
        Get-Jdk
        $jdk = Find-Jdk
    }
    if (-not $jdk) { Stop-Here '还是没找到 JDK 25。请把 build-log.txt 发给 Claude。' }
    Say "用的 JDK：$jdk"
    Say ''

    $env:JAVA_HOME = $jdk
    $env:GRADLE_USER_HOME = "$root\.gradle-home"
    $env:GRADLE_OPTS = '-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Duser.language=en -Duser.country=US'
    Remove-Item -Path "$root\build\libs\*.jar" -ErrorAction SilentlyContinue

    & cmd.exe /c '.\gradlew.bat build --console=plain 2>&1' | ForEach-Object {
        Write-Host $_
        $log.WriteLine([string]$_)
    }
    if ($LASTEXITCODE -ne 0) {
        Stop-Here '编译没成功。请把这个文件夹里的 build-log.txt 发给 Claude 来修。'
    }

    $jar = Get-ChildItem -Path "$root\build\libs\*.jar" | Where-Object { $_.Name -notmatch 'sources' } | Select-Object -First 1
    if (-not $jar) { Stop-Here '编译完了却没找到 jar。请把 build-log.txt 发给 Claude。' }
    Say ''
    Say "插件在这里：$($jar.FullName)" Green
    Say '把它放进 mods 文件夹，和 Meteor、Baritone 放在一起。'
    Say '=== 编译成功' Green
    $log.Close()
    explorer.exe "/select,$($jar.FullName)"
} catch {
    Stop-Here "脚本出错了：$_"
}
