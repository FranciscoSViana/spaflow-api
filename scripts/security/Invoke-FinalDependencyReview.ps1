param(
    [string]$ProjectRoot = (Get-Location).Path
)

$ErrorActionPreference = "Stop"

$root = (Resolve-Path -LiteralPath $ProjectRoot).Path
$wrapper = Join-Path $root "gradlew.bat"

if (-not (Test-Path -LiteralPath $wrapper)) {
    throw "Gradle Wrapper nao encontrado."
}

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"

$reportDirectory = Join-Path `
    $root "reports\security\final-review-$timestamp"

New-Item `
    -ItemType Directory `
    -Path $reportDirectory `
    -Force | Out-Null

$temporaryDirectory = Join-Path `
    ([System.IO.Path]::GetTempPath()) `
    ("spaflow-security-" + [Guid]::NewGuid().ToString("N"))

New-Item `
    -ItemType Directory `
    -Path $temporaryDirectory | Out-Null

$initScript = Join-Path $temporaryDirectory "inventory.gradle"

$gradleSource = @'
import groovy.json.JsonOutput
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.UnresolvedDependencyResult

gradle.projectsEvaluated {

    def root = gradle.rootProject

    root.tasks.register("spaFlowFinalDependencyInventory") {

        doLast {

            def entries = []
            def unresolved = []

            def collectDependencies = { configuration, scope ->

                if (configuration == null ||
                        !configuration.canBeResolved) {
                    throw new GradleException(
                            "Configuration unavailable: " + scope
                    )
                }

                def result = configuration.incoming.resolutionResult

                result.allComponents.each { component ->

                    def id = component.id

                    if (id instanceof ModuleComponentIdentifier) {

                        entries.add([
                            group: id.group,
                            artifact: id.module,
                            version: id.version,
                            scope: scope
                        ])
                    }
                }

                result.allDependencies.each { dependency ->

                    if (dependency instanceof UnresolvedDependencyResult) {

                        unresolved.add([
                            scope: scope,
                            requested: dependency.requested.displayName
                        ])
                    }
                }
            }

            root.allprojects.each { project ->

                ["runtimeClasspath", "testRuntimeClasspath"].each { name ->

                    def configuration =
                            project.configurations.findByName(name)

                    if (configuration != null) {

                        collectDependencies(
                                configuration,
                                project.path + ":" + name
                        )
                    }
                }

                def buildClasspath =
                        project.buildscript.configurations
                                .findByName("classpath")

                if (buildClasspath != null) {

                    collectDependencies(
                            buildClasspath,
                            project.path + ":buildClasspath"
                    )
                }
            }

            def destination = root.findProperty(
                    "spaFlowInventoryOutput"
            )

            if (destination == null) {
                throw new GradleException(
                        "Inventory destination missing."
                )
            }

            new File(destination.toString()).setText(
                    JsonOutput.prettyPrint(
                            JsonOutput.toJson([
                                dependencies: entries,
                                unresolved: unresolved
                            ])
                    ),
                    "UTF-8"
            )

            if (!unresolved.isEmpty()) {
                throw new GradleException(
                        "Unresolved dependencies detected."
                )
            }
        }
    }
}
'@

$utf8 = New-Object System.Text.UTF8Encoding($false)

[System.IO.File]::WriteAllText(
    $initScript,
    $gradleSource,
    $utf8
)

$inventoryPath = Join-Path `
    $reportDirectory "dependency-inventory.json"

$findingsPath = Join-Path `
    $reportDirectory "vulnerability-findings.json"

$resultPath = Join-Path `
    $reportDirectory "security-review-result.json"

$findings = New-Object `
    'System.Collections.Generic.List[object]'

$dependencyCount = 0
$queriedCount = 0
$completed = $false
$failureType = $null
$startedAt = Get-Date

function Write-JsonFile {

    param(
        [string]$Path,
        [object]$Value
    )

    $json = ConvertTo-Json `
        -InputObject $Value `
        -Depth 20

    [System.IO.File]::WriteAllText(
        $Path,
        $json,
        $utf8
    )
}

Push-Location $root

try {

    Write-Host ""
    Write-Host "=== INVENTARIO GRADLE ===" `
        -ForegroundColor Cyan

    & $wrapper `
        --init-script $initScript `
        "-PspaFlowInventoryOutput=$inventoryPath" `
        spaFlowFinalDependencyInventory `
        --no-configuration-cache `
        --no-build-cache `
        --console=plain

    if ($LASTEXITCODE -ne 0) {
        throw "Falha na resolucao de dependencias."
    }

    if (-not (Test-Path -LiteralPath $inventoryPath)) {
        throw "Inventario nao gerado."
    }

    $inventory = Get-Content `
        -LiteralPath $inventoryPath `
        -Raw | ConvertFrom-Json

    if (@($inventory.unresolved).Count -gt 0) {
        throw "Existem dependencias nao resolvidas."
    }

    $dependencies = @(

        $inventory.dependencies |

            Group-Object {
                "$($_.group):$($_.artifact):$($_.version)"
            } |

            ForEach-Object {

                $first = $_.Group[0]

                [PSCustomObject]@{
                    Group = $first.group
                    Artifact = $first.artifact
                    Version = $first.version
                    Scopes = @(
                        $_.Group.scope |
                            Sort-Object -Unique
                    )
                }
            }
    )

    $dependencyCount = $dependencies.Count

    if ($dependencyCount -eq 0) {
        throw "Nenhuma dependencia identificada."
    }

    $dependencies |

        Select-Object `
            Group,
            Artifact,
            Version,
            @{
                Name = "Scopes"
                Expression = {
                    $_.Scopes -join ";"
                }
            } |

        Export-Csv `
            -LiteralPath (
                Join-Path $reportDirectory "dependencies.csv"
            ) `
            -NoTypeInformation `
            -Encoding UTF8

    Write-Host ""
    Write-Host "Dependencias unicas: $dependencyCount"

    Write-Host ""
    Write-Host "=== VERSOES CORRIGIDAS ===" `
        -ForegroundColor Cyan

    $dependencies |

        Where-Object {
            $_.Group -eq "org.apache.commons" -and
            $_.Artifact -in @(
                "commons-compress",
                "commons-lang3"
            )
        } |

        Format-Table Group, Artifact, Version, Scopes `
            -AutoSize -Wrap

    Write-Host ""
    Write-Host "=== CONSULTA OSV ===" `
        -ForegroundColor Cyan

    $batchSize = 50

    for (
        $offset = 0;
        $offset -lt $dependencyCount;
        $offset += $batchSize
    ) {

        $last = [Math]::Min(
            $offset + $batchSize - 1,
            $dependencyCount - 1
        )

        $batch = @(
            $dependencies[$offset..$last]
        )

        $pending = @(

            foreach ($dependency in $batch) {

                [PSCustomObject]@{
                    Dependency = $dependency
                    PageToken = $null
                    SeenTokens = @()
                }
            }
        )

        while ($pending.Count -gt 0) {

            $queries = @(

                foreach ($item in $pending) {

                    $dependency = $item.Dependency

                    $query = @{
                        package = @{
                            ecosystem = "Maven"
                            name = (
                                "$($dependency.Group):" +
                                "$($dependency.Artifact)"
                            )
                        }
                        version = $dependency.Version
                    }

                    if ($item.PageToken) {
                        $query.page_token = $item.PageToken
                    }

                    $query
                }
            )

            $payload = ConvertTo-Json `
                -InputObject @{
                    queries = $queries
                } `
                -Depth 10 `
                -Compress

            $response = $null

            for ($attempt = 1; $attempt -le 3; $attempt++) {

                try {

                    $response = Invoke-RestMethod `
                        -Uri "https://api.osv.dev/v1/querybatch" `
                        -Method Post `
                        -ContentType "application/json" `
                        -Body $payload `
                        -TimeoutSec 60

                    break

                } catch {

                    if ($attempt -eq 3) {
                        throw
                    }

                    Start-Sleep -Seconds ($attempt * 2)
                }
            }

            $results = @($response.results)

            if ($results.Count -ne $pending.Count) {
                throw "Resposta OSV incompleta."
            }

            $nextPending = @()

            for ($i = 0; $i -lt $pending.Count; $i++) {

                $item = $pending[$i]
                $dependency = $item.Dependency
                $result = $results[$i]

                if ($null -eq $result) {
                    throw "Resultado OSV ausente."
                }

                foreach ($vulnerability in @($result.vulns)) {

                    if (
                        $null -eq $vulnerability -or
                        [string]::IsNullOrWhiteSpace(
                            $vulnerability.id
                        )
                    ) {
                        continue
                    }

                    $findings.Add(

                        [PSCustomObject]@{
                            Group = $dependency.Group
                            Artifact = $dependency.Artifact
                            Version = $dependency.Version
                            Scopes = $dependency.Scopes
                            VulnerabilityId = $vulnerability.id
                            Modified = $vulnerability.modified
                        }
                    )
                }

                $nextToken = $result.next_page_token

                if (
                    -not [string]::IsNullOrWhiteSpace(
                        $nextToken
                    )
                ) {

                    if ($item.SeenTokens -contains $nextToken) {
                        throw "Paginacao OSV repetida."
                    }

                    $item.SeenTokens += $nextToken
                    $item.PageToken = $nextToken

                    $nextPending += $item

                } else {

                    $queriedCount++
                }
            }

            $pending = @($nextPending)
        }

        Write-Host (
            "Consultadas: " +
            "$queriedCount/$dependencyCount"
        )
    }

    $completed = (
        $queriedCount -eq $dependencyCount
    )

} catch {

    $failureType = $_.Exception.GetType().FullName

    Write-Warning (
        "Auditoria incompleta: $failureType"
    )

} finally {

    Pop-Location

    Remove-Item `
        -LiteralPath $temporaryDirectory `
        -Recurse `
        -Force
}

$uniqueFindings = @(

    $findings |

        Sort-Object `
            Group,
            Artifact,
            Version,
            VulnerabilityId `
            -Unique
)

$runtimeFindings = @(

    $uniqueFindings |

        Where-Object {
            @(
                $_.Scopes |
                    Where-Object {
                        $_ -match ':runtimeClasspath$'
                    }
            ).Count -gt 0
        }
)

Write-JsonFile `
    -Path $findingsPath `
    -Value @($uniqueFindings)

$result = [PSCustomObject]@{

    DependencyCount = $dependencyCount

    QueriedCount = $queriedCount

    VulnerabilityCheckCompleted = $completed

    VulnerabilityFindings = $uniqueFindings.Count

    RuntimeFindings = $runtimeFindings.Count

    UniqueVulnerabilityIds = @(
        $uniqueFindings.VulnerabilityId |
            Sort-Object -Unique
    ).Count

    FailureType = $failureType

    DependencyGateApproved = (
        $completed -and
        $uniqueFindings.Count -eq 0
    )

    DurationSeconds = [Math]::Round(
        ((Get-Date) - $startedAt).TotalSeconds,
        2
    )

    ReportDirectory = $reportDirectory

    TestsExecuted = $false

    SourceFilesModified = $false
}

Write-JsonFile `
    -Path $resultPath `
    -Value $result

Write-Host ""
Write-Host "=== RESULTADO FINAL ===" `
    -ForegroundColor Cyan

$result | Format-List

if ($uniqueFindings.Count -gt 0) {

    Write-Host ""
    Write-Host "=== VULNERABILIDADES ===" `
        -ForegroundColor Yellow

    $uniqueFindings |
        Format-Table -AutoSize -Wrap
}

if ($result.DependencyGateApproved) {

    Write-Host "DEPENDENCY GATE: APPROVED" `
        -ForegroundColor Green

} else {

    Write-Warning "DEPENDENCY GATE: NOT APPROVED"

    exit 1
}