[CmdletBinding(DefaultParameterSetName = "Full")]
param(
    [Parameter(
        Mandatory = $true,
        ParameterSetName = "Report"
    )]
    [switch]$ReportOnly,

    [Parameter(
        Mandatory = $true,
        ParameterSetName = "Complete"
    )]
    [switch]$CompleteBooking,

    [Parameter(ParameterSetName = "Report")]
    [Parameter(
        Mandatory = $true,
        ParameterSetName = "Complete"
    )]
    [ValidatePattern('^\d{8}-\d{6}-\d{3}$')]
    [string]$ReportId
)

$ErrorActionPreference = "Stop"

$scriptVersion = "3.0.0"

$root = Split-Path -Parent $PSScriptRoot

$reportsRoot = Join-Path `
    $root "reports\notification-final"

$resultsDirectory = Join-Path `
    $root "build\test-results\test"

$gradle = Join-Path $root "gradlew.bat"

$expectedModules = [ordered]@{
    booking      = @{ Suites = 2; Tests = 23 }
    financial    = @{ Suites = 21; Tests = 350 }
    notification = @{ Suites = 37; Tests = 460 }
    security     = @{ Suites = 1; Tests = 3 }
    tenant       = @{ Suites = 1; Tests = 10 }
}

$expectedBooking = [ordered]@{
    "RecordBookingStatusHistoryUseCaseTest" = 18
    "RecordBookingRescheduleHistoryEventTest" = 5
}

$expectedIntegration = [ordered]@{
    "NotificationPersistenceIntegrationTest" = 10
    "NotificationHttpIntegrationTest" = 32
    "NotificationAdminAuditIntegrationTest" = 14
    "BookingNotificationTransactionalIntegrationTest" = 8
    "BookingNotificationLifecycleIntegrationTest" = 7
    "FinancialNotificationTransactionalIntegrationTest" = 8
    "BookingReminderReconciliationIntegrationTest" = 12
    "BookingReminderReconciliationIntegrityIntegrationTest" = 5
    "NotificationDispatchIntegrationTest" = 12
    "NotificationWorkerIntegrationTest" = 7
}

$expectedNamedSuites = [ordered]@{}

foreach ($key in $expectedBooking.Keys) {
    $expectedNamedSuites[$key] = $expectedBooking[$key]
}

foreach ($key in $expectedIntegration.Keys) {
    $expectedNamedSuites[$key] = $expectedIntegration[$key]
}

$expectedNamedSuites["JwtRoleConverterAccessTest"] = 3

$expectedNamedSuites["TenantProvisioningIntegrationTest"] = 10

$expectedSuiteCount = 62
$expectedTestCount = 846

function Get-ModuleName {

    param([string]$ClassName)

    switch -Regex ($ClassName) {

        '\.JwtRoleConverterAccessTest$' {
            return "security"
        }

        '^com\.spaflow\.booking\.' {
            return "booking"
        }

        '^com\.spaflow\.financial\.' {
            return "financial"
        }

        '^com\.spaflow\.notification\.' {
            return "notification"
        }

        '^com\.spaflow\.tenant\.' {
            return "tenant"
        }

        default {
            return "unknown"
        }
    }
}

function Read-JUnitResults {

    param(
        [Parameter(Mandatory)]
        [string]$Directory
    )

    if (-not (Test-Path -LiteralPath $Directory)) {
        throw "Diretorio JUnit inexistente: $Directory"
    }

    $files = @(
        Get-ChildItem `
            -LiteralPath $Directory `
            -Filter "TEST-*.xml" `
            -File
    )

    foreach ($file in $files) {

        [xml]$document = Get-Content `
            -LiteralPath $file.FullName `
            -Raw `
            -Encoding UTF8

        $suite = $document.testsuite

        if ($null -eq $suite) {
            throw "XML JUnit invalido: $($file.Name)"
        }

        $className = [string]$suite.name

        if ([string]::IsNullOrWhiteSpace($className)) {
            throw "Suite sem nome: $($file.Name)"
        }

        foreach ($attribute in @(
            "tests", "failures", "errors", "skipped"
        )) {

            if (-not $suite.HasAttribute($attribute)) {
                throw "Contador ausente: $attribute"
            }
        }

        $tests = [int]$suite.tests
        $failed = [int]$suite.failures
        $errors = [int]$suite.errors
        $skipped = [int]$suite.skipped

        if (
            $tests -le 0 -or
            $failed -lt 0 -or
            $errors -lt 0 -or
            $skipped -lt 0 -or
            ($failed + $errors + $skipped) -gt $tests
        ) {
            throw "Contadores invalidos: $className"
        }

        $testCases = @(
            $suite.SelectNodes("testcase")
        )

        if ($testCases.Count -ne $tests) {
            throw "Quantidade de casos divergente: $className"
        }

        $actualFailures = @(
            $suite.SelectNodes("testcase/failure")
        ).Count

        $actualErrors = @(
            $suite.SelectNodes("testcase/error")
        ).Count

        $actualSkipped = @(
            $suite.SelectNodes("testcase/skipped")
        ).Count

        if (
            $actualFailures -ne $failed -or
            $actualErrors -ne $errors -or
            $actualSkipped -ne $skipped
        ) {
            throw "Resultados JUnit divergentes: $className"
        }

        $passed = $tests - $failed - $errors - $skipped

        [PSCustomObject]@{
            Modulo     = Get-ModuleName $className
            Classe     = $className
            Suite      = ($className -split '\.')[-1]
            Executados = $tests
            Aprovados  = $passed
            Falhas     = $failed
            Erros      = $errors
            Ignorados  = $skipped
            Aprovado   = (
                $failed -eq 0 -and
                $errors -eq 0 -and
                $skipped -eq 0
            )
        }
    }
}

function Get-ModuleSummary {

    param(
        [object[]]$Rows
    )

    foreach ($moduleName in $expectedModules.Keys) {

        $items = @(
            $Rows | Where-Object {
                $_.Modulo -eq $moduleName
            }
        )

        $expected = $expectedModules[$moduleName]

        $executed = [int](
            $items | Measure-Object Executados -Sum
        ).Sum

        $passed = [int](
            $items | Measure-Object Aprovados -Sum
        ).Sum

        $failed = [int](
            $items | Measure-Object Falhas -Sum
        ).Sum

        $errors = [int](
            $items | Measure-Object Erros -Sum
        ).Sum

        $skipped = [int](
            $items | Measure-Object Ignorados -Sum
        ).Sum

        [PSCustomObject]@{
            Modulo          = $moduleName
            SuitesEsperadas = $expected.Suites
            Suites          = $items.Count
            Esperados       = $expected.Tests
            Executados      = $executed
            Aprovados       = $passed
            Falhas          = $failed
            Erros           = $errors
            Ignorados       = $skipped
            Aprovado        = (
                $items.Count -eq $expected.Suites -and
                $executed -eq $expected.Tests -and
                $passed -eq $expected.Tests -and
                $failed -eq 0 -and
                $errors -eq 0 -and
                $skipped -eq 0
            )
        }
    }
}

function Get-InvalidNamedSuites {

    param(
        [object[]]$Rows,

        [System.Collections.IDictionary]$Expected
    )

    foreach ($name in $Expected.Keys) {

        $matches = @(
            $Rows | Where-Object {
                $_.Suite -eq $name
            }
        )

        if ($matches.Count -ne 1) {

            [PSCustomObject]@{
                Suite    = $name
                Motivo   = "Quantidade de suites invalida"
                Esperado = 1
                Obtido   = $matches.Count
            }

            continue
        }

        if (
            $matches[0].Executados -ne $Expected[$name] -or
            -not $matches[0].Aprovado
        ) {

            [PSCustomObject]@{
                Suite    = $name
                Motivo   = "Quantidade ou resultado invalido"
                Esperado = $Expected[$name]
                Obtido   = $matches[0].Executados
            }
        }
    }
}

function Show-Report {

    param(
        [Parameter(Mandatory)]
        [string]$Directory
    )

    foreach ($name in @(
        "summary.json",
        "diagnostics.json",
        "modules.csv",
        "suites.csv"
    )) {

        $path = Join-Path $Directory $name

        if (-not (Test-Path -LiteralPath $path)) {
            throw "Relatorio ausente: $path"
        }
    }

    Write-Host ""
    Write-Host "RESULTADOS POR SUITE" `
        -ForegroundColor Cyan

    Import-Csv `
        -LiteralPath (Join-Path $Directory "suites.csv") |
        Sort-Object Modulo, Suite |
        Format-Table `
            Modulo, Suite, Executados, Aprovados, `
            Falhas, Erros, Ignorados, Aprovado `
            -AutoSize |
        Out-Host

    Write-Host ""
    Write-Host "RESULTADOS POR MODULO" `
        -ForegroundColor Cyan

    Import-Csv `
        -LiteralPath (Join-Path $Directory "modules.csv") |
        Format-Table -AutoSize |
        Out-Host

    $result = Get-Content `
        -LiteralPath (Join-Path $Directory "summary.json") `
        -Raw |
        ConvertFrom-Json

    Write-Host ""
    Write-Host "RESULTADO CONSOLIDADO" `
        -ForegroundColor Cyan

    $result | Format-List | Out-Host

    if ($result.Aprovado -eq $true) {

        Write-Host ""
        Write-Host "[OK] REGRESSAO FINAL APROVADA" `
            -ForegroundColor Green

        return $true
    }

    Write-Host ""
    Write-Host "[ERRO] REGRESSAO FINAL NAO APROVADA" `
        -ForegroundColor Red

    Get-Content `
        -LiteralPath (
            Join-Path $Directory "diagnostics.json"
        ) `
        -Raw |
        Out-Host

    return $false
}

# =============================================
# CONSULTA DE RELATORIO EXISTENTE
# =============================================

if ($ReportOnly) {

    if ([string]::IsNullOrWhiteSpace($ReportId)) {

        $latest = Get-ChildItem `
            -LiteralPath $reportsRoot `
            -Directory |
            Where-Object {
                Test-Path -LiteralPath (
                    Join-Path $_.FullName "summary.json"
                )
            } |
            Sort-Object Name -Descending |
            Select-Object -First 1

        if ($null -eq $latest) {
            throw "Nenhum relatorio encontrado."
        }

        $directory = $latest.FullName

    } else {

        $directory = Join-Path $reportsRoot $ReportId
    }

    $approved = Show-Report -Directory $directory

    if ($approved) {
        exit 0
    }

    exit 1
}

# =============================================
# PREPARACAO
# =============================================

if (-not (Test-Path -LiteralPath $gradle)) {
    throw "Gradle Wrapper nao encontrado."
}

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss-fff"

$reportDirectory = Join-Path `
    $reportsRoot $timestamp

$xmlDirectory = Join-Path `
    $reportDirectory "junit-xml"

New-Item `
    -ItemType Directory `
    -Path $xmlDirectory `
    -Force |
    Out-Null

$baseReportDirectory = $null

$baseGradleExitCode = $null

$mode = "FULL"

# =============================================
# VALIDACAO DA EXECUCAO ANTERIOR
# =============================================

if ($CompleteBooking) {

    $mode = "COMPLEMENTARY_BOOKING"

    $baseReportDirectory = Join-Path `
        $reportsRoot $ReportId

    $baseSummaryPath = Join-Path `
        $baseReportDirectory "summary.json"

    $baseXmlDirectory = Join-Path `
        $baseReportDirectory "junit-xml"

    $baseSummary = Get-Content `
        -LiteralPath $baseSummaryPath `
        -Raw |
        ConvertFrom-Json

    $baseGradleExitCode = [int]$baseSummary.GradleExitCode

    if (
        $baseGradleExitCode -ne 0 -or
        $baseSummary.SuitesEncontradas -ne 60 -or
        $baseSummary.TestesExecutados -ne 823 -or
        $baseSummary.TestesAprovados -ne 823 -or
        $baseSummary.Falhas -ne 0 -or
        $baseSummary.Erros -ne 0 -or
        $baseSummary.Ignorados -ne 0
    ) {
        throw "Relatorio base nao atende aos criterios."
    }

    $baseRows = @(
        Read-JUnitResults -Directory $baseXmlDirectory
    )

    $baseDuplicates = @(
        $baseRows |
            Group-Object Classe |
            Where-Object { $_.Count -gt 1 }
    )

    if (
        $baseRows.Count -ne 60 -or
        $baseDuplicates.Count -ne 0
    ) {
        throw "Inventario XML base invalido."
    }

    $baseModules = @(
        Get-ModuleSummary -Rows $baseRows
    )

    foreach ($module in $baseModules) {

        if ($module.Modulo -eq "booking") {

            if (
                $module.Suites -ne 0 -or
                $module.Executados -ne 0
            ) {
                throw "Relatorio base contem booking."
            }

        } elseif (-not $module.Aprovado) {

            throw "Modulo base invalido: $($module.Modulo)"
        }
    }

    $invalidBaseRows = @(
        $baseRows | Where-Object {
            -not $_.Aprovado -or
            $_.Modulo -eq "unknown"
        }
    )

    if ($invalidBaseRows.Count -ne 0) {
        throw "Relatorio base possui suites invalidas."
    }

    $invalidBaseIntegration = @(
        Get-InvalidNamedSuites `
            -Rows $baseRows `
            -Expected $expectedIntegration
    )

    if ($invalidBaseIntegration.Count -ne 0) {
        throw "Integracoes do relatorio base invalidas."
    }

    Write-Host ""
    Write-Host "Base validada: 823 testes aprovados." `
        -ForegroundColor Green

    Write-Host "Serão executados somente 23 testes."

    $confirmation = Read-Host `
        "O codigo Java, recursos e configuracoes de testes permanecem inalterados desde a execucao base? Digite SIM"

    if ($confirmation -cne "SIM") {

        throw "Complementacao cancelada. Execute o modo completo."
    }

    Get-ChildItem `
        -LiteralPath $baseXmlDirectory `
        -Filter "TEST-*.xml" `
        -File |
        ForEach-Object {

            Copy-Item `
                -LiteralPath $_.FullName `
                -Destination $xmlDirectory
        }

    Copy-Item `
        -LiteralPath $baseSummaryPath `
        -Destination (
            Join-Path $reportDirectory "base-summary.json"
        )

    $baseLog = Join-Path `
        $baseReportDirectory "gradle.log"

    if (Test-Path -LiteralPath $baseLog) {

        Copy-Item `
            -LiteralPath $baseLog `
            -Destination (
                Join-Path $reportDirectory "base-gradle.log"
            )
    }
}

# =============================================
# FILTROS CORRETOS
# =============================================

$gradleArguments = @(
    "compileJava"
    "compileTestJava"
    "test"

    "--tests"
    "com.spaflow.booking.application.usecase.RecordBookingStatusHistoryUseCaseTest"

    "--tests"
    "com.spaflow.booking.application.usecase.RecordBookingRescheduleHistoryEventTest"
)

if (-not $CompleteBooking) {

    $gradleArguments += @(
        "--tests"
        "com.spaflow.financial.*"

        "--tests"
        "com.spaflow.notification.*"

        "--tests"
        "*JwtRoleConverterAccessTest"

        "--tests"
        "*TenantProvisioningIntegrationTest"
    )
}

$gradleArguments += @(
    "--no-build-cache"
    "--rerun-tasks"
    "--no-parallel"
    "--max-workers=1"
    "--console=plain"
    "--stacktrace"
)

# =============================================
# EXECUCAO
# =============================================

$startedAt = Get-Date

$stopwatch = [System.Diagnostics.Stopwatch]::StartNew()

$gradleExitCode = -1

$logFile = Join-Path `
    $reportDirectory "gradle.log"

Write-Host ""
Write-Host "============================================="
Write-Host " SPAFLOW - F4.4.H"
Write-Host " REGRESSAO FINAL DE NOTIFICACOES"
Write-Host "============================================="
Write-Host ""

Write-Host "Versao: $scriptVersion"
Write-Host "Modo: $mode"
Write-Host "Inicio: $startedAt"
Write-Host "Relatorios: $reportDirectory"
Write-Host ""

Push-Location $root

try {

    $previousPreference = $ErrorActionPreference

    try {

        $ErrorActionPreference = "Continue"

        & $gradle @gradleArguments 2>&1 |
            ForEach-Object {
                $_.ToString()
            } |
            Tee-Object -FilePath $logFile |
            Out-Host

        $gradleExitCode = $LASTEXITCODE

    } finally {

        $ErrorActionPreference = $previousPreference
    }

} finally {

    Pop-Location

    $stopwatch.Stop()
}

# =============================================
# ARQUIVAMENTO DA EXECUCAO ATUAL
# =============================================

$currentFiles = @()

$outdatedFiles = @()

$duplicateFiles = @()

if (Test-Path -LiteralPath $resultsDirectory) {

    foreach ($file in @(
        Get-ChildItem `
            -LiteralPath $resultsDirectory `
            -Filter "TEST-*.xml" `
            -File
    )) {

        if ($file.LastWriteTime -lt $startedAt) {

            $outdatedFiles += $file.Name

            continue
        }

        $destination = Join-Path `
            $xmlDirectory $file.Name

        if (Test-Path -LiteralPath $destination) {

            $duplicateFiles += $file.Name

            continue
        }

        Copy-Item `
            -LiteralPath $file.FullName `
            -Destination $destination

        $currentFiles += $file.Name
    }
}

# =============================================
# CONSOLIDACAO DOS XMLS
# =============================================

$rows = @(
    Read-JUnitResults -Directory $xmlDirectory
)

$moduleSummary = @(
    Get-ModuleSummary -Rows $rows
)

$duplicateSuites = @(
    $rows |
        Group-Object Classe |
        Where-Object {
            $_.Count -gt 1
        } |
        Select-Object Name, Count
)

$unexpectedSuites = @(
    $rows | Where-Object {

        $_.Modulo -eq "unknown" -or

        (
            $_.Modulo -eq "booking" -and
            -not $expectedBooking.Contains($_.Suite)
        )
    }
)

$invalidNamedSuites = @(
    Get-InvalidNamedSuites `
        -Rows $rows `
        -Expected $expectedNamedSuites
)

$rejectedModules = @(
    $moduleSummary | Where-Object {
        -not $_.Aprovado
    }
)

$rejectedSuites = @(
    $rows | Where-Object {
        -not $_.Aprovado
    }
)

$executedTotal = [int](
    $rows | Measure-Object Executados -Sum
).Sum

$passedTotal = [int](
    $rows | Measure-Object Aprovados -Sum
).Sum

$failedTotal = [int](
    $rows | Measure-Object Falhas -Sum
).Sum

$errorTotal = [int](
    $rows | Measure-Object Erros -Sum
).Sum

$skippedTotal = [int](
    $rows | Measure-Object Ignorados -Sum
).Sum

$expectedCurrentFiles = $expectedSuiteCount

if ($CompleteBooking) {
    $expectedCurrentFiles = 2
}

$approved = (
    $gradleExitCode -eq 0 -and
    $currentFiles.Count -eq $expectedCurrentFiles -and
    $rows.Count -eq $expectedSuiteCount -and
    $executedTotal -eq $expectedTestCount -and
    $passedTotal -eq $expectedTestCount -and
    $failedTotal -eq 0 -and
    $errorTotal -eq 0 -and
    $skippedTotal -eq 0 -and
    $duplicateSuites.Count -eq 0 -and
    $duplicateFiles.Count -eq 0 -and
    $outdatedFiles.Count -eq 0 -and
    $unexpectedSuites.Count -eq 0 -and
    $invalidNamedSuites.Count -eq 0 -and
    $rejectedModules.Count -eq 0 -and
    $rejectedSuites.Count -eq 0
)

$result = [PSCustomObject]@{
    ScriptVersion         = $scriptVersion
    Modo                  = $mode
    Inicio                = $startedAt.ToString("o")
    Fim                   = (Get-Date).ToString("o")
    DuracaoSegundos       = [math]::Round(
        $stopwatch.Elapsed.TotalSeconds, 2
    )
    GradleExitCode        = $gradleExitCode
    GradleExitCodeBase    = $baseGradleExitCode
    RelatorioBase         = $baseReportDirectory
    SuitesEsperadas       = $expectedSuiteCount
    SuitesEncontradas     = $rows.Count
    SuitesExecucaoAtual   = $currentFiles.Count
    SuitesDuplicadas      = $duplicateSuites.Count
    ArquivosDuplicados    = $duplicateFiles.Count
    SuitesAntigas         = $outdatedFiles.Count
    SuitesInesperadas     = $unexpectedSuites.Count
    SuitesNominaisInvalidas = $invalidNamedSuites.Count
    SuitesReprovadas      = $rejectedSuites.Count
    ModulosReprovados     = $rejectedModules.Count
    TestesEsperados       = $expectedTestCount
    TestesExecutados      = $executedTotal
    TestesAprovados       = $passedTotal
    Falhas                = $failedTotal
    Erros                 = $errorTotal
    Ignorados             = $skippedTotal
    Aprovado              = $approved
    DiretorioRelatorios   = $reportDirectory
}

$diagnostics = [PSCustomObject]@{
    SuitesDuplicadas        = $duplicateSuites
    ArquivosDuplicados      = $duplicateFiles
    SuitesAntigas           = $outdatedFiles
    SuitesInesperadas       = $unexpectedSuites
    SuitesNominaisInvalidas = $invalidNamedSuites
    ModulosReprovados       = $rejectedModules
    SuitesReprovadas        = $rejectedSuites
}

# =============================================
# PERSISTENCIA DAS EVIDENCIAS
# =============================================

if ($rows.Count -gt 0) {

    $rows |
        Export-Csv `
            -LiteralPath (
                Join-Path $reportDirectory "suites.csv"
            ) `
            -NoTypeInformation `
            -Encoding UTF8

} else {

    '"Modulo","Classe","Suite","Executados","Aprovados","Falhas","Erros","Ignorados","Aprovado"' |
        Set-Content `
            -LiteralPath (
                Join-Path $reportDirectory "suites.csv"
            ) `
            -Encoding UTF8
}

$moduleSummary |
    Export-Csv `
        -LiteralPath (
            Join-Path $reportDirectory "modules.csv"
        ) `
        -NoTypeInformation `
        -Encoding UTF8

$result |
    ConvertTo-Json -Depth 8 |
    Set-Content `
        -LiteralPath (
            Join-Path $reportDirectory "summary.json"
        ) `
        -Encoding UTF8

$diagnostics |
    ConvertTo-Json -Depth 10 |
    Set-Content `
        -LiteralPath (
            Join-Path $reportDirectory "diagnostics.json"
        ) `
        -Encoding UTF8

# =============================================
# EXIBICAO FINAL
# =============================================

$finalApproved = Show-Report `
    -Directory $reportDirectory

if ($finalApproved) {
    exit 0
}

exit 1