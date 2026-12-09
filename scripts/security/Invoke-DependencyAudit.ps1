param(
    [switch]$SkipTestDependencies
)

$ErrorActionPreference = "Stop"

$previousApproved = 866

$startedAt = Get-Date

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"

$projectRoot = [System.IO.Path]::GetFullPath(
    (Join-Path $PSScriptRoot "..\..")
)

$gradleWrapper = Join-Path $projectRoot "gradlew.bat"

$auditProject = Join-Path $projectRoot "security-audit"

$auditBuildFile = Join-Path $auditProject "build.gradle"

$auditSettingsFile = Join-Path $auditProject "settings.gradle"

$reportRoot = Join-Path `
    $projectRoot `
    "reports\security\dependency-audit-$timestamp"

$workRoot = Join-Path `
    $projectRoot `
    "build\security-audit\$timestamp"

$runtimeInput = Join-Path $workRoot "runtime"

$testInput = Join-Path $workRoot "test"

$sbomOutput = Join-Path $reportRoot "sbom"

$runtimeOutput = Join-Path $reportRoot "runtime"

$testOutput = Join-Path $reportRoot "test"

$initScript = Join-Path $workRoot "audit.init.gradle"

$utf8 = New-Object System.Text.UTF8Encoding($false)

function Assert-RequiredFile {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path
    )

    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "Arquivo obrigatorio nao encontrado: $Path"
    }
}

function Invoke-GradleCommand {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Name,

        [Parameter(Mandatory = $true)]
        [string[]]$Arguments
    )

    Write-Host ""
    Write-Host "=== $Name ===" -ForegroundColor Cyan

    & $gradleWrapper @Arguments

    $exitCode = $LASTEXITCODE

    if ($exitCode -ne 0) {
        throw "$Name falhou. ExitCode: $exitCode"
    }

    Write-Host "[OK] $Name" -ForegroundColor Green
}

function Get-VulnerabilitySummary {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ReportPath,

        [Parameter(Mandatory = $true)]
        [string]$Scope
    )

    Assert-RequiredFile -Path $ReportPath

    $report = Get-Content `
        -LiteralPath $ReportPath `
        -Raw |
        ConvertFrom-Json

    if (
        $null -eq $report.PSObject.Properties["dependencies"] `
        -or $null -eq $report.scanInfo
    ) {
        throw "Relatorio de vulnerabilidades invalido: $Scope"
    }

    $dependencies = @(
        $report.dependencies |
            Where-Object { $null -ne $_ }
    )

    if ($dependencies.Count -eq 0) {
        throw "Nenhuma dependencia analisada: $Scope"
    }

    $findings = @(
        foreach ($dependency in $dependencies) {

            foreach ($vulnerability in @(
                $dependency.vulnerabilities
            )) {

                if ($null -eq $vulnerability) {
                    continue
                }

                $severity = "UNKNOWN"

                if (
                    -not [string]::IsNullOrWhiteSpace(
                        [string]$vulnerability.severity
                    )
                ) {
                    $severity = (
                        [string]$vulnerability.severity
                    ).ToUpperInvariant()
                }

                $score = $null

                foreach ($cvssProperty in @(
                    "cvssv4",
                    "cvssv3",
                    "cvssv2"
                )) {

                    $cvss = $vulnerability.$cvssProperty

                    if ($null -eq $cvss) {
                        continue
                    }

                    if ($null -ne $cvss.baseScore) {
                        $score = [double]$cvss.baseScore
                        break
                    }

                    if ($null -ne $cvss.score) {
                        $score = [double]$cvss.score
                        break
                    }
                }

                [PSCustomObject]@{
                    Scope = $Scope
                    Dependency = $dependency.fileName
                    Vulnerability = $vulnerability.name
                    Source = $vulnerability.source
                    Severity = $severity
                    CVSS = $score
                }
            }
        }
    )

    $findingsFile = Join-Path `
        (Split-Path -Parent $ReportPath) `
        "vulnerability-findings.csv"

    if ($findings.Count -gt 0) {

        $findings |
            Sort-Object CVSS -Descending |
            Export-Csv `
                -LiteralPath $findingsFile `
                -NoTypeInformation `
                -Encoding UTF8

    } else {

        [System.IO.File]::WriteAllText(
            $findingsFile,
            "Scope,Dependency,Vulnerability,Source,Severity,CVSS",
            $utf8
        )
    }

    $uniqueVulnerabilities = @(
        $findings |
            Where-Object {
                -not [string]::IsNullOrWhiteSpace(
                    $_.Vulnerability
                )
            } |
            Select-Object `
                -ExpandProperty Vulnerability `
                -Unique
    )

    return [PSCustomObject]@{
        Scope = $Scope

        Dependencies = $dependencies.Count

        VulnerableDependencies = @(
            $dependencies |
                Where-Object {
                    @(
                        $_.vulnerabilities |
                            Where-Object { $null -ne $_ }
                    ).Count -gt 0
                }
        ).Count

        Findings = $findings.Count

        UniqueVulnerabilities = $uniqueVulnerabilities.Count

        Critical = @(
            $findings |
                Where-Object {
                    $_.Severity -eq "CRITICAL"
                }
        ).Count

        High = @(
            $findings |
                Where-Object {
                    $_.Severity -eq "HIGH"
                }
        ).Count

        Medium = @(
            $findings |
                Where-Object {
                    $_.Severity -eq "MEDIUM" `
                    -or $_.Severity -eq "MODERATE"
                }
        ).Count

        Low = @(
            $findings |
                Where-Object {
                    $_.Severity -eq "LOW"
                }
        ).Count

        Unknown = @(
            $findings |
                Where-Object {
                    $_.Severity -notin @(
                        "CRITICAL",
                        "HIGH",
                        "MEDIUM",
                        "MODERATE",
                        "LOW"
                    )
                }
        ).Count

        Report = $ReportPath
    }
}

Assert-RequiredFile -Path $gradleWrapper
Assert-RequiredFile -Path $auditBuildFile
Assert-RequiredFile -Path $auditSettingsFile

if (
    [string]::IsNullOrWhiteSpace(
        $env:NVD_API_KEY
    )
) {
    throw "Defina NVD_API_KEY antes de executar a auditoria."
}

$directories = @(
    $reportRoot,
    $workRoot,
    $runtimeInput,
    $testInput,
    $sbomOutput,
    $runtimeOutput,
    $testOutput
)

foreach ($directory in $directories) {

    New-Item `
        -ItemType Directory `
        -Path $directory `
        -Force |
        Out-Null
}

$gradleInitContent = @'
initscript {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }

    dependencies {
        classpath(
            'org.cyclonedx.bom:org.cyclonedx.bom.gradle.plugin:3.6.1'
        )
    }
}

gradle.projectsEvaluated {

    def project = gradle.rootProject

    project.pluginManager.apply(
        'org.cyclonedx.bom'
    )

    def auditRoot = project.providers
            .gradleProperty('spaflowAuditRoot')
            .get()

    def sbomRoot = project.providers
            .gradleProperty('spaflowSbomRoot')
            .get()

    project.tasks.named('cyclonedxDirectBom') {

        includeConfigs = ['runtimeClasspath']

        jsonOutput.set(
            project.file("${sbomRoot}/bom.json")
        )

        xmlOutput.set(
            project.file("${sbomRoot}/bom.xml")
        )
    }

    project.tasks.register(
        'spaflowExportAuditDependencies'
    ) {

        doLast {

            def runtime = project.configurations
                    .getByName('runtimeClasspath')

            def testRuntime = project.configurations
                    .getByName('testRuntimeClasspath')

            def runtimeArtifacts = runtime.incoming
                    .artifacts.artifacts

            def testArtifacts = testRuntime.incoming
                    .artifacts.artifacts

            def runtimeFiles = runtimeArtifacts
                    .collect {
                        it.file.canonicalPath
                    }
                    .toSet()

            def exportArtifacts = {
                artifacts,
                destination,
                excludedFiles ->

                artifacts.each { artifact ->

                    def source = artifact.file

                    if (
                        excludedFiles.contains(
                            source.canonicalPath
                        )
                    ) {
                        return
                    }

                    def component = artifact.id
                            .componentIdentifier

                    def componentPath

                    if (
                        component instanceof
                        org.gradle.api.artifacts.component.ModuleComponentIdentifier
                    ) {

                        componentPath =
                            "${component.group}/" +
                            "${component.module}/" +
                            "${component.version}"

                    } else {

                        def digest = java.security
                                .MessageDigest
                                .getInstance('SHA-256')
                                .digest(
                                    source.canonicalPath
                                        .getBytes('UTF-8')
                                )
                                .encodeHex()
                                .toString()

                        componentPath = "other/${digest}"
                    }

                    project.copy {

                        from source

                        into project.file(
                            "${destination}/${componentPath}"
                        )
                    }
                }
            }

            exportArtifacts(
                runtimeArtifacts,
                "${auditRoot}/runtime",
                [] as Set
            )

            exportArtifacts(
                testArtifacts,
                "${auditRoot}/test",
                runtimeFiles
            )
        }
    }
}
'@

[System.IO.File]::WriteAllText(
    $initScript,
    $gradleInitContent,
    $utf8
)

$commonArguments = @(
    "--console=plain",
    "--no-parallel",
    "--max-workers=1",
    "--no-configuration-cache",
    "--no-build-cache",
    "--no-daemon"
)

$summary = @()

$auditCompleted = $false

Push-Location $projectRoot

try {

    Write-Host ""
    Write-Host "SPAFLOW - F6.HP.C.02" `
        -ForegroundColor Cyan

    Write-Host "Auditoria de dependencias"
    Write-Host "Checkpoint anterior: $previousApproved"

    $exportArguments = @(
        "-I",
        $initScript,
        "-PspaflowAuditRoot=$workRoot",
        "-PspaflowSbomRoot=$sbomOutput",
        "cyclonedxDirectBom",
        "spaflowExportAuditDependencies",
        "--rerun-tasks"
    ) + $commonArguments

    Invoke-GradleCommand `
        -Name "SBOM e exportacao de dependencias" `
        -Arguments $exportArguments

    $sbomJson = Join-Path $sbomOutput "bom.json"

    $sbomXml = Join-Path $sbomOutput "bom.xml"

    Assert-RequiredFile -Path $sbomJson
    Assert-RequiredFile -Path $sbomXml

    $sbom = Get-Content `
        -LiteralPath $sbomJson `
        -Raw |
        ConvertFrom-Json

    if ($sbom.bomFormat -ne "CycloneDX") {
        throw "Formato SBOM invalido."
    }

    $sbomComponents = @(
        $sbom.components |
            Where-Object { $null -ne $_ }
    ).Count

    if ($sbomComponents -eq 0) {
        throw "SBOM sem componentes."
    }

    $runtimeArtifacts = @(
        Get-ChildItem `
            -LiteralPath $runtimeInput `
            -File `
            -Recurse
    )

    if ($runtimeArtifacts.Count -eq 0) {
        throw "Nenhum artefato de runtime exportado."
    }

    $runtimeArguments = @(
        "-p",
        $auditProject,
        "-PauditInputDirectory=$runtimeInput",
        "-PauditOutputDirectory=$runtimeOutput",
        "dependencyCheckAnalyze",
        "--rerun-tasks"
    ) + $commonArguments

    Invoke-GradleCommand `
        -Name "OWASP Dependency-Check - Runtime" `
        -Arguments $runtimeArguments

    $runtimeReport = Join-Path `
        $runtimeOutput `
        "dependency-check-report.json"

    $summary += Get-VulnerabilitySummary `
        -ReportPath $runtimeReport `
        -Scope "RUNTIME"

    if (-not $SkipTestDependencies) {

        $testArtifacts = @(
            Get-ChildItem `
                -LiteralPath $testInput `
                -File `
                -Recurse
        )

        if ($testArtifacts.Count -eq 0) {
            throw "Nenhum artefato de teste exclusivo exportado."
        }

        $testArguments = @(
            "-p",
            $auditProject,
            "-PauditInputDirectory=$testInput",
            "-PauditOutputDirectory=$testOutput",
            "dependencyCheckAnalyze",
            "--rerun-tasks"
        ) + $commonArguments

        Invoke-GradleCommand `
            -Name "OWASP Dependency-Check - Testes" `
            -Arguments $testArguments

        $testReport = Join-Path `
            $testOutput `
            "dependency-check-report.json"

        $summary += Get-VulnerabilitySummary `
            -ReportPath $testReport `
            -Scope "TEST_ONLY"
    }

    $summaryFile = Join-Path `
        $reportRoot `
        "audit-summary.json"

    $summary |
        ConvertTo-Json -Depth 10 |
        Set-Content `
            -LiteralPath $summaryFile `
            -Encoding UTF8

    $auditCompleted = $true

    Write-Host ""
    Write-Host "=== VULNERABILIDADES IDENTIFICADAS ==="

    $summary |
        Format-Table `
            Scope,
            Dependencies,
            VulnerableDependencies,
            Findings,
            UniqueVulnerabilities,
            Critical,
            High,
            Medium,
            Low,
            Unknown `
            -AutoSize

    Write-Host ""
    Write-Host "=== RESULTADO CONSOLIDADO ==="

    $result = [PSCustomObject]@{

        Checkpoint = "F6.HP.C.02.02/C.02.03"

        SbomGenerated = $true

        SbomFormat = $sbom.bomFormat

        SbomSpecVersion = $sbom.specVersion

        SbomComponents = $sbomComponents

        RuntimeArtifacts = $runtimeArtifacts.Count

        RuntimeScanExecuted = $true

        TestOnlyScanExecuted = (
            -not $SkipTestDependencies
        )

        BuildClasspathScanExecuted = $false

        Findings = (
            $summary |
                Measure-Object Findings -Sum
        ).Sum

        Critical = (
            $summary |
                Measure-Object Critical -Sum
        ).Sum

        High = (
            $summary |
                Measure-Object High -Sum
        ).Sum

        Medium = (
            $summary |
                Measure-Object Medium -Sum
        ).Sum

        Low = (
            $summary |
                Measure-Object Low -Sum
        ).Sum

        Unknown = (
            $summary |
                Measure-Object Unknown -Sum
        ).Sum

        VulnerabilityTriageCompleted = $false

        SecurityGateApproved = $false

        TestsExecuted = $false

        MainBuildFileModifiedByScript = $false

        SourceCodeModifiedByScript = $false

        DatabaseModifiedByScript = $false

        MigrationsModifiedByScript = $false

        ConsolidatedF6Passed = $previousApproved

        DurationSeconds = [Math]::Round(
            ((Get-Date) - $startedAt).TotalSeconds,
            2
        )

        ReportDirectory = $reportRoot

        AuditCompleted = $auditCompleted
    }

    $result | Format-List

    $resultFile = Join-Path `
        $reportRoot `
        "audit-result.json"

    $result |
        ConvertTo-Json -Depth 10 |
        Set-Content `
            -LiteralPath $resultFile `
            -Encoding UTF8

    $hashFile = Join-Path `
        $reportRoot `
        "SHA256SUMS.txt"

    $hashLines = @(
        Get-ChildItem `
            -LiteralPath $reportRoot `
            -File `
            -Recurse |
            Where-Object {
                $_.FullName -ne $hashFile
            } |
            Sort-Object FullName |
            ForEach-Object {

                $hash = Get-FileHash `
                    -LiteralPath $_.FullName `
                    -Algorithm SHA256

                $relativePath = $_.FullName.Substring(
                    $reportRoot.Length + 1
                )

                "$($hash.Hash)  $relativePath"
            }
    )

    [System.IO.File]::WriteAllLines(
        $hashFile,
        [string[]]$hashLines,
        $utf8
    )

    Write-Host ""
    Write-Host "[OK] SBOM gerado." `
        -ForegroundColor Green

    Write-Host "[OK] Auditoria executada." `
        -ForegroundColor Green

    Write-Host "[OK] Evidencias e SHA-256 gerados." `
        -ForegroundColor Green

    Write-Host "[OK] Checkpoint F6 mantido em $previousApproved." `
        -ForegroundColor Green

    Write-Host "[PENDENTE] Classificacao e tratamento das CVEs." `
        -ForegroundColor Yellow

} finally {

    Pop-Location

    if (-not $auditCompleted) {

        Write-Warning `
            "Auditoria incompleta. Checkpoint F6 preservado."

        Write-Warning `
            "Consulte os relatorios parciais em: $reportRoot"
    }
}