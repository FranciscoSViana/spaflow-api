[CmdletBinding()]
param()

Set-StrictMode -Version Latest

$ErrorActionPreference = "Stop"

# ==========================================
# CONFIGURACAO
# ==========================================

$checkpoint = "F6.HP.C.01"

$previousApproved = 866

$root = (Get-Location).Path

$gradleWrapper = Join-Path `
    $root `
    "gradlew.bat"

$buildFile = Join-Path `
    $root `
    "build.gradle"

$reportsRoot = Join-Path `
    $root `
    "reports\security"

$timestamp = Get-Date `
    -Format "yyyyMMdd-HHmmss"

$reportDirectory = Join-Path `
    $reportsRoot `
    "dependency-inventory-$timestamp"

$reportFile = Join-Path `
    $reportDirectory `
    "spaflow-dependency-inventory-$timestamp.txt"

$encoding = New-Object `
    System.Text.UTF8Encoding($false)

$builder = New-Object `
    System.Text.StringBuilder

$executionResults = New-Object `
    System.Collections.Generic.List[object]

$startedAt = [DateTime]::UtcNow

# ==========================================
# FUNCOES
# ==========================================

function Add-ReportLine {

    param(
        [AllowEmptyString()]
        [string]$Value = ""
    )

    [void]$script:builder.AppendLine($Value)
}

function Add-ReportSection {

    param(
        [Parameter(Mandatory = $true)]
        [string]$Title
    )

    Add-ReportLine ""

    Add-ReportLine ("=" * 90)

    Add-ReportLine $Title

    Add-ReportLine ("=" * 90)

    Add-ReportLine ""
}

function Protect-ReportText {

    param(
        [AllowEmptyString()]
        [string]$Value
    )

    if ([string]::IsNullOrEmpty($Value)) {
        return $Value
    }

    $protected = $Value

    # Chaves privadas PEM.

    $protected = [regex]::Replace(
        $protected,
        '(?s)-----BEGIN [^-]*PRIVATE KEY-----.*?-----END [^-]*PRIVATE KEY-----',
        '[PRIVATE KEY REDACTED]'
    )

    # Tokens JWT.

    $protected = [regex]::Replace(
        $protected,
        '\beyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\b',
        '[JWT REDACTED]'
    )

    # Credenciais em URLs.

    $protected = [regex]::Replace(
        $protected,
        '(?i)(https?://)[^/\s@]+@',
        '$1[REDACTED]@'
    )

    # Propriedades sensiveis.

    $protected = [regex]::Replace(
        $protected,
        '(?im)^(\s*[\w.-]*(?:password|secret|token|private[-_.]?key|api[-_.]?key)[\w.-]*\s*[:=]\s*).+$',
        '$1[REDACTED]'
    )

    # Authorization Bearer.

    $protected = [regex]::Replace(
        $protected,
        '(?i)(Bearer\s+)[A-Za-z0-9._~+/=-]+',
        '$1[REDACTED]'
    )

    return $protected
}

function Invoke-GradleReport {

    param(
        [Parameter(Mandatory = $true)]
        [string]$Name,

        [Parameter(Mandatory = $true)]
        [string[]]$Arguments
    )

    Write-Host ""

    Write-Host `
        "[EXEC] $Name" `
        -ForegroundColor Cyan

    Add-ReportSection $Name

    $commandArguments = @($Arguments) + @(
        "--console=plain",
        "--no-parallel",
        "--max-workers=1"
    )

    Add-ReportLine (
        "Comando: gradlew.bat " +
        ($commandArguments -join " ")
    )

    Add-ReportLine ""

    $commandStartedAt = [DateTime]::UtcNow

    $previousErrorPreference = `
        $ErrorActionPreference

    try {

        $ErrorActionPreference = "Continue"

        $output = @(
            & $script:gradleWrapper `
                @commandArguments 2>&1
        )

        $exitCode = $LASTEXITCODE

    } finally {

        $ErrorActionPreference = `
            $previousErrorPreference
    }

    $duration = (
        [DateTime]::UtcNow -
        $commandStartedAt
    ).TotalSeconds

    $outputText = (
        $output |
            ForEach-Object {
                $_.ToString()
            }
    ) -join [Environment]::NewLine

    $safeOutput = Protect-ReportText `
        -Value $outputText

    Add-ReportLine $safeOutput

    Add-ReportLine ""

    Add-ReportLine "ExitCode: $exitCode"

    Add-ReportLine (
        "DurationSeconds: " +
        [Math]::Round($duration, 2)
    )

    # Gradle pode exibir dependencias FAILED
    # mesmo quando o comando retorna exit code 0.

    $resolutionFailed = (
        $outputText -match `
            '(?im)^\s*.*(?:\sFAILED\s*$|Could not resolve|Could not find)'
    )

    $success = (
        $exitCode -eq 0 `
        -and -not $resolutionFailed
    )

    $script:executionResults.Add(
        [PSCustomObject]@{
            Name = $Name
            ExitCode = $exitCode
            ResolutionFailed = $resolutionFailed
            DurationSeconds = [Math]::Round(
                $duration,
                2
            )
            Success = $success
        }
    )

    if ($success) {

        Write-Host `
            "[OK] $Name" `
            -ForegroundColor Green

    } else {

        Write-Host `
            "[WARN] $Name" `
            -ForegroundColor Yellow
    }
}

# ==========================================
# VALIDACOES INICIAIS
# ==========================================

if (-not (Test-Path -LiteralPath $gradleWrapper)) {

    throw "Gradle Wrapper nao encontrado."
}

if (-not (Test-Path -LiteralPath $buildFile)) {

    throw "Execute na raiz do backend SpaFlow."
}

if (-not (
    Get-Command git `
        -ErrorAction SilentlyContinue
)) {

    throw "Git nao encontrado."
}

[void](New-Item `
    -ItemType Directory `
    -Path $reportDirectory `
    -Force)

Write-Host ""

Write-Host `
    "SPAFLOW - F6.HP.C.01" `
    -ForegroundColor Cyan

Write-Host "Inventario de dependencias"

Write-Host "Checkpoint anterior: $previousApproved"

Write-Host ""

# ==========================================
# 1. METADADOS
# ==========================================

Add-ReportSection "METADADOS DA AUDITORIA"

Add-ReportLine "Projeto: SpaFlow"

Add-ReportLine "Checkpoint: $checkpoint"

Add-ReportLine (
    "Data UTC: " +
    [DateTime]::UtcNow.ToString("o")
)

Add-ReportLine (
    "PowerShell: " +
    $PSVersionTable.PSVersion.ToString()
)

Add-ReportLine (
    "Checkpoint F6 aprovado: " +
    $previousApproved
)

$branch = & git branch --show-current

if ($LASTEXITCODE -ne 0) {

    throw "Nao foi possivel identificar a branch."
}

$commit = & git rev-parse HEAD

if ($LASTEXITCODE -ne 0) {

    throw "Nao foi possivel identificar o commit."
}

Add-ReportLine "Branch: $branch"

Add-ReportLine "Commit: $commit"

# ==========================================
# 2. ESTADO DO REPOSITORIO
# ==========================================

Add-ReportSection "ESTADO DO REPOSITORIO"

$gitStatus = @(
    & git status --short
)

if ($LASTEXITCODE -ne 0) {

    throw "Falha ao consultar git status."
}

if ($gitStatus.Count -eq 0) {

    Add-ReportLine "Working tree limpa."

} else {

    foreach ($line in $gitStatus) {

        Add-ReportLine (
            Protect-ReportText `
                -Value $line.ToString()
        )
    }
}

# ==========================================
# 3. GRADLE E JVM
# ==========================================

Invoke-GradleReport `
    -Name "GRADLE E JVM" `
    -Arguments @(
        "--version"
    )

# ==========================================
# 4. ARQUIVOS DE BUILD
# ==========================================

Add-ReportSection "ARQUIVOS DE BUILD"

$buildFiles = @(
    "build.gradle",
    "settings.gradle",
    "gradle\wrapper\gradle-wrapper.properties",
    "gradle\libs.versions.toml",
    "gradle.lockfile",
    ".gitignore"
)

foreach ($relativePath in $buildFiles) {

    $filePath = Join-Path `
        $root `
        $relativePath

    if (Test-Path -LiteralPath $filePath) {

        Add-ReportSection `
            "ARQUIVO: $relativePath"

        $content = [System.IO.File]::ReadAllText(
            $filePath
        )

        Add-ReportLine (
            Protect-ReportText `
                -Value $content
        )
    }
}

# ==========================================
# 5. DEPENDENCIAS POR CONFIGURACAO
# ==========================================

$configurations = @(
    "compileClasspath",
    "runtimeClasspath",
    "testCompileClasspath",
    "testRuntimeClasspath",
    "annotationProcessor"
)

foreach ($configuration in $configurations) {

    Invoke-GradleReport `
        -Name "DEPENDENCIAS: $configuration" `
        -Arguments @(
            "dependencies",
            "--configuration",
            $configuration
        )
}

# ==========================================
# 6. DEPENDENCIAS DO BUILD
# ==========================================

Invoke-GradleReport `
    -Name "DEPENDENCIAS DO AMBIENTE DE BUILD" `
    -Arguments @(
        "buildEnvironment"
    )

# ==========================================
# 7. COMPONENTES CRITICOS
# ==========================================

$criticalDependencies = @(
    "spring-boot",
    "spring-core",
    "spring-web",
    "spring-webmvc",
    "spring-security-core",
    "spring-security-web",
    "spring-security-config",
    "spring-security-oauth2-jose",
    "spring-security-oauth2-resource-server",
    "tomcat-embed-core",
    "tomcat-embed-websocket",
    "jackson-databind",
    "jackson-core",
    "jackson-annotations",
    "nimbus-jose-jwt",
    "bcprov-jdk18on",
    "postgresql",
    "hibernate-core",
    "hibernate-validator",
    "flyway-core",
    "flyway-database-postgresql",
    "HikariCP",
    "logback-classic",
    "logback-core",
    "slf4j-api",
    "springdoc-openapi",
    "swagger-ui",
    "angus-mail",
    "snakeyaml"
)

foreach ($dependency in $criticalDependencies) {

    Invoke-GradleReport `
        -Name "RUNTIME INSIGHT: $dependency" `
        -Arguments @(
            "dependencyInsight",
            "--configuration",
            "runtimeClasspath",
            "--dependency",
            $dependency
        )
}

# ==========================================
# 8. COMPONENTES DE TESTE
# ==========================================

$testDependencies = @(
    "testcontainers",
    "junit-jupiter",
    "mockito-core",
    "byte-buddy",
    "docker-java",
    "wiremock"
)

foreach ($dependency in $testDependencies) {

    Invoke-GradleReport `
        -Name "TEST INSIGHT: $dependency" `
        -Arguments @(
            "dependencyInsight",
            "--configuration",
            "testRuntimeClasspath",
            "--dependency",
            $dependency
        )
}

# ==========================================
# 9. ARQUIVOS POTENCIALMENTE SENSIVEIS
# ==========================================

Add-ReportSection `
    "INVENTARIO DE ARQUIVOS SENSIVEIS"

$trackedFiles = @(
    & git ls-files
)

if ($LASTEXITCODE -ne 0) {

    throw "Falha ao listar arquivos rastreados."
}

$sensitiveFiles = @(
    $trackedFiles |
        Where-Object {

            $_ -match `
                '(?i)(^|/)\.env($|\.)' `
            -or $_ -match `
                '(?i)\.(pem|key|p12|pfx|jks|keystore|kdbx)$' `
            -or $_ -match `
                '(?i)(^|/)(credentials|secrets)(/|\.|$)' `
            -or $_ -match `
                '(?i)(private[-_]?key|jwt-private|service[-_]?account)' `
            -or $_ -match `
                '(?i)(^|/)gradle\.properties$'
        }
)

Add-ReportLine (
    "Arquivos rastreados: " +
    $trackedFiles.Count
)

Add-ReportLine (
    "Arquivos candidatos a revisao: " +
    $sensitiveFiles.Count
)

Add-ReportLine ""

if ($sensitiveFiles.Count -eq 0) {

    Add-ReportLine (
        "Nenhum candidato identificado " +
        "pelos padroes de nomes."
    )

} else {

    foreach ($file in $sensitiveFiles) {

        Add-ReportLine "REVISAR: $file"
    }
}

Add-ReportLine ""

Add-ReportLine (
    "O inventario analisa nomes de arquivos. " +
    "Nao comprova ausencia de secrets no codigo " +
    "ou no historico Git."
)

# ==========================================
# 10. INVENTARIO CI/CD
# ==========================================

Add-ReportSection "INVENTARIO CI/CD"

$workflowFiles = @(
    $trackedFiles |
        Where-Object {

            $_ -match `
                '(?i)^\.github/workflows/.*\.ya?ml$' `
            -or $_ -match `
                '(?i)^\.github/dependabot\.ya?ml$' `
            -or $_ -match `
                '(?i)(^|/)Dockerfile[^/]*$' `
            -or $_ -match `
                '(?i)(^|/)(docker-compose|compose)[^/]*\.ya?ml$'
        }
)

Add-ReportLine (
    "Arquivos de infraestrutura e CI/CD: " +
    $workflowFiles.Count
)

foreach ($file in $workflowFiles) {

    Add-ReportLine $file
}

# ==========================================
# 11. CONSOLIDACAO
# ==========================================

$successfulCommands = @(
    $executionResults |
        Where-Object {
            $_.Success
        }
).Count

$failedCommands = @(
    $executionResults |
        Where-Object {
            -not $_.Success
        }
).Count

$inventoryApproved = (
    $executionResults.Count -gt 0 `
    -and $failedCommands -eq 0
)

$durationSeconds = [Math]::Round(
    (
        [DateTime]::UtcNow -
        $startedAt
    ).TotalSeconds,
    2
)

Add-ReportSection "RESULTADO CONSOLIDADO"

foreach ($result in $executionResults) {

    Add-ReportLine (
        "{0} | ExitCode={1} | " +
        "ResolutionFailed={2} | " +
        "DurationSeconds={3} | Success={4}" `
        -f $result.Name,
           $result.ExitCode,
           $result.ResolutionFailed,
           $result.DurationSeconds,
           $result.Success
    )
}

Add-ReportLine ""

Add-ReportLine (
    "CommandsExecuted: " +
    $executionResults.Count
)

Add-ReportLine (
    "SuccessfulCommands: " +
    $successfulCommands
)

Add-ReportLine (
    "FailedCommands: " +
    $failedCommands
)

Add-ReportLine (
    "SensitiveFileCandidates: " +
    $sensitiveFiles.Count
)

Add-ReportLine (
    "InventoryApproved: " +
    $inventoryApproved
)

Add-ReportLine "VulnerabilityScanExecuted: False"

Add-ReportLine "TestsExecuted: False"

Add-ReportLine "SourceCodeModifiedByScript: False"

Add-ReportLine "DatabaseModifiedByScript: False"

Add-ReportLine "MigrationsModifiedByScript: False"

Add-ReportLine "BuildFileModifiedByScript: False"

Add-ReportLine (
    "ConsolidatedF6Passed: " +
    $previousApproved
)

Add-ReportLine (
    "DurationSeconds: " +
    $durationSeconds
)

# ==========================================
# 12. GRAVACAO DO RELATORIO
# ==========================================

[System.IO.File]::WriteAllText(
    $reportFile,
    $builder.ToString(),
    $encoding
)

$hash = (
    Get-FileHash `
        -LiteralPath $reportFile `
        -Algorithm SHA256
).Hash

$hashFile = "$reportFile.sha256"

[System.IO.File]::WriteAllText(
    $hashFile,
    $hash,
    $encoding
)

$reportSize = [Math]::Round(
    (
        Get-Item `
            -LiteralPath $reportFile
    ).Length / 1KB,
    2
)

# ==========================================
# 13. RESULTADO NO TERMINAL
# ==========================================

Write-Host ""

Write-Host `
    "=== RESULTADO CONSOLIDADO ===" `
    -ForegroundColor Cyan

$executionResults |
    Format-Table -AutoSize

[PSCustomObject]@{
    Checkpoint = $checkpoint
    CommandsExecuted = $executionResults.Count
    SuccessfulCommands = $successfulCommands
    FailedCommands = $failedCommands
    TrackedFiles = $trackedFiles.Count
    SensitiveFileCandidates = $sensitiveFiles.Count
    InfrastructureFiles = $workflowFiles.Count
    DurationSeconds = $durationSeconds
    ReportSizeKB = $reportSize
    ReportFile = $reportFile
    SHA256 = $hash
    VulnerabilityScanExecuted = $false
    TestsExecuted = $false
    SourceCodeModifiedByScript = $false
    DatabaseModifiedByScript = $false
    MigrationsModifiedByScript = $false
    BuildFileModifiedByScript = $false
    ConsolidatedF6Passed = $previousApproved
    InventoryApproved = $inventoryApproved
} | Format-List

if (-not $inventoryApproved) {

    Write-Host ""

    Write-Host `
        "[WARN] Inventario concluido com pendencias." `
        -ForegroundColor Yellow

    Write-Host "Relatorio preservado: $reportFile"

    throw "Existem comandos de auditoria com falha."
}

Write-Host ""

Write-Host `
    "[OK] Inventario de dependencias concluido." `
    -ForegroundColor Green

Write-Host `
    "[OK] Dependencias de runtime e testes analisadas." `
    -ForegroundColor Green

Write-Host `
    "[OK] Relatorio e SHA-256 gerados." `
    -ForegroundColor Green

Write-Host `
    "[OK] Checkpoint F6 mantido em $previousApproved." `
    -ForegroundColor Green