[CmdletBinding()]
param(
    [string]$InventoryPath = "",

    [switch]$SkipOnlineVulnerabilityCheck
)

Set-StrictMode -Version Latest

$ErrorActionPreference = "Stop"

# ==========================================
# CONFIGURACAO
# ==========================================

$checkpoint = "F6.HP.C.02/C.03/C.04/C.05"

$previousApproved = 866

$startedAt = [DateTime]::UtcNow

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"

$root = [System.IO.Path]::GetFullPath(
    (Join-Path $PSScriptRoot "..\..")
)

$reportsRoot = Join-Path $root "reports\security"

$reportDirectory = Join-Path `
    $reportsRoot `
    "security-review-$timestamp"

$utf8 = New-Object System.Text.UTF8Encoding($false)

$osvEndpoint = "https://api.osv.dev/v1/querybatch"

$batchSize = 50

# ==========================================
# FUNCOES AUXILIARES
# ==========================================

function Get-PropertyValue {

    param(
        $Object,

        [string]$Name
    )

    if ($null -eq $Object) {
        return $null
    }

    $property = $Object.PSObject.Properties[$Name]

    if ($null -eq $property) {
        return $null
    }

    return $property.Value
}

function Save-JsonReport {

    param(
        [string]$Path,

        $Data
    )

    $json = ConvertTo-Json `
        -InputObject $Data `
        -Depth 30

    [System.IO.File]::WriteAllText(
        $Path,
        $json,
        $script:utf8
    )
}

function Save-CsvReport {

    param(
        [string]$Path,

        [object[]]$Data,

        [string]$Header
    )

    if ($Data.Count -eq 0) {

        [System.IO.File]::WriteAllText(
            $Path,
            $Header + [Environment]::NewLine,
            $script:utf8
        )

        return
    }

    $Data |
        Export-Csv `
            -LiteralPath $Path `
            -NoTypeInformation `
            -Encoding UTF8
}

# ==========================================
# VALIDACOES INICIAIS
# ==========================================

if (-not (
    Test-Path -LiteralPath (
        Join-Path $root "gradlew.bat"
    )
)) {
    throw "Raiz do backend SpaFlow nao identificada."
}

if (-not (
    Get-Command git -ErrorAction SilentlyContinue
)) {
    throw "Git nao encontrado."
}

if (-not (
    Test-Path -LiteralPath $reportsRoot
)) {
    throw "Diretorio de inventarios nao encontrado."
}

if ([string]::IsNullOrWhiteSpace($InventoryPath)) {

    $latestInventory = Get-ChildItem `
        -LiteralPath $reportsRoot `
        -Recurse `
        -File `
        -Filter "spaflow-dependency-inventory-*.txt" |
        Sort-Object LastWriteTimeUtc -Descending |
        Select-Object -First 1

    if ($null -eq $latestInventory) {
        throw "Nenhum inventario de dependencias encontrado."
    }

    $InventoryPath = $latestInventory.FullName
}

if (-not (
    Test-Path -LiteralPath $InventoryPath -PathType Leaf
)) {
    throw "Inventario informado nao encontrado."
}

$InventoryPath = (
    Resolve-Path -LiteralPath $InventoryPath
).Path

[void](New-Item `
    -ItemType Directory `
    -Path $reportDirectory `
    -Force)

Write-Host ""
Write-Host "SPAFLOW - SECURITY REVIEW" `
    -ForegroundColor Cyan

Write-Host "Checkpoint: $checkpoint"
Write-Host "Testes acumulados: $previousApproved"
Write-Host "Inventario: $InventoryPath"

# ==========================================
# 1. INTEGRIDADE DO INVENTARIO
# ==========================================

$inventoryHash = (
    Get-FileHash `
        -LiteralPath $InventoryPath `
        -Algorithm SHA256
).Hash

$inventoryHashFile = "$InventoryPath.sha256"

$inventoryIntegrityVerified = $false

if (Test-Path -LiteralPath $inventoryHashFile) {

    $expectedHash = (
        Get-Content `
            -LiteralPath $inventoryHashFile `
            -Raw
    ).Trim()

    if ($expectedHash -ne $inventoryHash) {
        throw "Hash do inventario divergente."
    }

    $inventoryIntegrityVerified = $true
}

Write-Host "[OK] Inventario carregado." `
    -ForegroundColor Green

# ==========================================
# 2. EXTRAIR DEPENDENCIAS RESOLVIDAS
# ==========================================

$inventoryLines = [System.IO.File]::ReadAllLines(
    $InventoryPath
)

$dependencyMap = @{}

$currentScope = $null

$coordinatePattern = `
    '(?:\+---|\\---)\s+' +
    '(?<group>[A-Za-z0-9_.-]+):' +
    '(?<artifact>[A-Za-z0-9_.-]+)' +
    '(?::(?<requested>[^\s]+))?' +
    '(?:\s+->\s+(?<resolved>[^\s]+))?'

foreach ($line in $inventoryLines) {

    if (
        $line -match `
        '^DEPENDENCIAS:\s+runtimeClasspath\s*$'
    ) {
        $currentScope = "RUNTIME"
        continue
    }

    if (
        $line -match `
        '^DEPENDENCIAS:\s+testRuntimeClasspath\s*$'
    ) {
        $currentScope = "TEST"
        continue
    }

    if (
        $line -match `
        '^DEPENDENCIAS DO AMBIENTE DE BUILD\s*$'
    ) {
        $currentScope = "BUILD"
        continue
    }

    if (
        $line -match `
        '^(DEPENDENCIAS:|RUNTIME INSIGHT:|TEST INSIGHT:|INVENTARIO|RESULTADO CONSOLIDADO)'
    ) {
        $currentScope = $null
        continue
    }

    if ($null -eq $currentScope) {
        continue
    }

    # Constraints de BOM nao sao artefatos
    # efetivamente presentes no classpath.

    if ($line -match '\(c\)\s*$') {
        continue
    }

    $match = [regex]::Match(
        $line,
        $coordinatePattern
    )

    if (-not $match.Success) {
        continue
    }

    $group = $match.Groups["group"].Value

    $artifact = $match.Groups["artifact"].Value

    $version = $match.Groups["resolved"].Value

    if ([string]::IsNullOrWhiteSpace($version)) {

        $version = $match.Groups["requested"].Value
    }

    if ([string]::IsNullOrWhiteSpace($version)) {
        continue
    }

    # Ignorar versoes dinamicas ou nao resolvidas.

    if (
        $version -notmatch `
        '^[0-9][A-Za-z0-9_.-]*$'
    ) {
        continue
    }

    $key = "${group}:${artifact}:${version}"

    if (-not $dependencyMap.ContainsKey($key)) {

        $dependencyMap[$key] = [PSCustomObject]@{

            Group = $group

            Artifact = $artifact

            Version = $version

            Scopes = New-Object `
                'System.Collections.Generic.HashSet[string]'
        }
    }

    [void]$dependencyMap[$key].Scopes.Add(
        $currentScope
    )
}

$dependencies = @(
    $dependencyMap.Values |
        Sort-Object Group, Artifact, Version |
        ForEach-Object {

            [PSCustomObject]@{

                Group = $_.Group

                Artifact = $_.Artifact

                Version = $_.Version

                Package = "$($_.Group):$($_.Artifact)"

                Scopes = (
                    @($_.Scopes) |
                        Sort-Object
                ) -join ","
            }
        }
)

if ($dependencies.Count -eq 0) {
    throw "Nenhuma dependencia extraida do inventario."
}

$runtimeDependencies = @(
    $dependencies |
        Where-Object {
            $_.Scopes -match '(^|,)RUNTIME(,|$)'
        }
)

if ($runtimeDependencies.Count -eq 0) {
    throw "Nenhuma dependencia de runtime identificada."
}

Save-CsvReport `
    -Path (
        Join-Path $reportDirectory "dependencies.csv"
    ) `
    -Data $dependencies `
    -Header "Group,Artifact,Version,Package,Scopes"

Write-Host ""
Write-Host "=== DEPENDENCIAS EXTRAIDAS ==="

[PSCustomObject]@{

    UniqueCoordinates = $dependencies.Count

    Runtime = $runtimeDependencies.Count

    Test = @(
        $dependencies |
            Where-Object {
                $_.Scopes -match '(^|,)TEST(,|$)'
            }
    ).Count

    Build = @(
        $dependencies |
            Where-Object {
                $_.Scopes -match '(^|,)BUILD(,|$)'
            }
    ).Count

} | Format-List

# ==========================================
# 3. CONSULTA DE VULNERABILIDADES OSV
# ==========================================

$vulnerabilityFindings = New-Object `
    'System.Collections.Generic.List[object]'

$onlineCheckCompleted = $false

$onlineCheckError = $false

$queriedDependencies = 0

if (-not $SkipOnlineVulnerabilityCheck) {

    Write-Host ""
    Write-Host "=== CONSULTA OSV ===" `
        -ForegroundColor Cyan

    try {

        for (
            $offset = 0;
            $offset -lt $dependencies.Count;
            $offset += $batchSize
        ) {

            $lastIndex = [Math]::Min(
                $offset + $batchSize - 1,
                $dependencies.Count - 1
            )

            $batch = @(
                $dependencies[$offset..$lastIndex]
            )

            $queries = @(
                foreach ($dependency in $batch) {

                    @{
                        package = @{
                            ecosystem = "Maven"
                            name = $dependency.Package
                        }

                        version = $dependency.Version
                    }
                }
            )

            $body = ConvertTo-Json `
                -InputObject @{
                    queries = $queries
                } `
                -Depth 10 `
                -Compress

            $response = $null

            $requestSucceeded = $false

            for (
                $attempt = 1;
                $attempt -le 3;
                $attempt++
            ) {

                try {

                    $response = Invoke-RestMethod `
                        -Uri $osvEndpoint `
                        -Method Post `
                        -ContentType "application/json" `
                        -Body $body `
                        -TimeoutSec 90

                    $requestSucceeded = $true

                    break

                } catch {

                    if ($attempt -lt 3) {

                        Start-Sleep `
                            -Seconds (5 * $attempt)
                    }
                }
            }

            if (-not $requestSucceeded) {
                throw "Falha na consulta ao OSV."
            }

            $results = @(
                Get-PropertyValue `
                    -Object $response `
                    -Name "results"
            )

            if ($results.Count -ne $batch.Count) {
                throw "Quantidade inesperada de resultados OSV."
            }

            for (
                $index = 0;
                $index -lt $batch.Count;
                $index++
            ) {

                $dependency = $batch[$index]

                $result = $results[$index]

                $vulnerabilities = @(
                    Get-PropertyValue `
                        -Object $result `
                        -Name "vulns"
                )

                foreach ($vulnerability in $vulnerabilities) {

                    if ($null -eq $vulnerability) {
                        continue
                    }

                    $id = Get-PropertyValue `
                        -Object $vulnerability `
                        -Name "id"

                    if (
                        [string]::IsNullOrWhiteSpace(
                            [string]$id
                        )
                    ) {
                        throw "Identificador OSV ausente."
                    }

                    $vulnerabilityFindings.Add(
                        [PSCustomObject]@{

                            Package = $dependency.Package

                            Version = $dependency.Version

                            Scopes = $dependency.Scopes

                            VulnerabilityId = [string]$id

                            Modified = Get-PropertyValue `
                                -Object $vulnerability `
                                -Name "modified"

                            Reference = (
                                "https://osv.dev/vulnerability/" +
                                [Uri]::EscapeDataString(
                                    [string]$id
                                )
                            )

                            TriageStatus = "PENDING"
                        }
                    )
                }
            }

            $queriedDependencies += $batch.Count

            Write-Host (
                "[OK] Consultadas: " +
                "$queriedDependencies/" +
                $dependencies.Count
            ) -ForegroundColor Green
        }

        $onlineCheckCompleted = (
            $queriedDependencies -eq
            $dependencies.Count
        )

    } catch {

        $onlineCheckError = $true

        Write-Warning (
            "Consulta OSV incompleta. " +
            "A auditoria local continuara."
        )
    }

} else {

    Write-Warning "Consulta OSV ignorada por parametro."
}

$osvFindings = @(
    $vulnerabilityFindings.ToArray()
)

Save-CsvReport `
    -Path (
        Join-Path `
            $reportDirectory `
            "vulnerability-findings.csv"
    ) `
    -Data $osvFindings `
    -Header (
        "Package,Version,Scopes,VulnerabilityId," +
        "Modified,Reference,TriageStatus"
    )

Save-JsonReport `
    -Path (
        Join-Path `
            $reportDirectory `
            "vulnerability-findings.json"
    ) `
    -Data $osvFindings

# ==========================================
# 4. INVENTARIO LOCAL DE ARQUIVOS
# ==========================================

Write-Host ""
Write-Host "=== AUDITORIA LOCAL ===" `
    -ForegroundColor Cyan

Push-Location $root

try {

    $gitCommit = & git rev-parse HEAD

    if ($LASTEXITCODE -ne 0) {
        throw "Falha ao identificar commit."
    }

    $gitFiles = @(
        & git `
            -c core.quotepath=false `
            ls-files `
            --cached `
            --others `
            --exclude-standard
    )

    if ($LASTEXITCODE -ne 0) {
        throw "Falha ao listar arquivos Git."
    }

} finally {

    Pop-Location
}

$gitFiles = @(
    $gitFiles |
        Sort-Object -Unique
)

$allowedExtensions = @(
    ".java",
    ".kt",
    ".groovy",
    ".gradle",
    ".properties",
    ".yml",
    ".yaml",
    ".json",
    ".xml",
    ".sql",
    ".ps1",
    ".sh",
    ".bat",
    ".cmd",
    ".env",
    ".toml",
    ".conf",
    ".ini"
)

# ==========================================
# 5. REGRAS DE AUDITORIA
# ==========================================

$rules = @(
    @{
        Id = "SEC-001"
        Category = "PRIVATE_KEY"
        Priority = "HIGH"
        Pattern = '-----BEGIN (?:RSA |EC |OPENSSH |ENCRYPTED )?PRIVATE KEY-----'
    },

    @{
        Id = "SEC-002"
        Category = "HARDCODED_CREDENTIAL"
        Priority = "HIGH"
        Pattern = '(?i)\b(?:password|secret|api[_-]?key|private[_-]?key|access[_-]?token|refresh[_-]?token)\s*[:=]\s*["''][^"''\r\n]{8,}["'']'
    },

    @{
        Id = "SEC-003"
        Category = "SECRET_DEFAULT_VALUE"
        Priority = "HIGH"
        Pattern = '(?i)\$\{[A-Z0-9_]*(?:PASSWORD|SECRET|TOKEN|PRIVATE_KEY|API_KEY|ENCRYPTION_KEY)[A-Z0-9_]*:[^}\s]+\}'
    },

    @{
        Id = "SEC-004"
        Category = "JWT_LITERAL"
        Priority = "HIGH"
        Pattern = '\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b'
    },

    @{
        Id = "SEC-005"
        Category = "CREDENTIAL_IN_URL"
        Priority = "HIGH"
        Pattern = '(?i)(?:https?|postgresql|mysql)://[^/\s:@]+:[^/\s@]+@'
    },

    @{
        Id = "SEC-006"
        Category = "SENSITIVE_LOGGING"
        Priority = "HIGH"
        Pattern = '(?i)\b(?:log|logger)\s*\.\s*(?:trace|debug|info|warn|error)\s*\(.*\b(?:password|secret|accessToken|refreshToken|authorization|otp|privateKey|verificationCode)\b'
    },

    @{
        Id = "SEC-007"
        Category = "STACK_TRACE"
        Priority = "MEDIUM"
        Pattern = '\.printStackTrace\s*\('
    },

    @{
        Id = "SEC-008"
        Category = "CONSOLE_OUTPUT"
        Priority = "MEDIUM"
        Pattern = '\bSystem\.(?:out|err)\.print(?:ln|f)?\s*\('
    },

    @{
        Id = "SEC-009"
        Category = "EXCEPTION_MESSAGE"
        Priority = "MEDIUM"
        Pattern = '\b[A-Za-z_][A-Za-z0-9_]*\.getMessage\s*\('
    },

    @{
        Id = "SEC-010"
        Category = "SENSITIVE_DEBUG_CONFIGURATION"
        Priority = "MEDIUM"
        Pattern = '(?i)^\s*(?:show-sql\s*:\s*true|include-stacktrace\s*:\s*always|include-message\s*:\s*always)'
    },

    @{
        Id = "SEC-011"
        Category = "PERMISSIVE_CORS"
        Priority = "HIGH"
        Pattern = '(?i)(?:setAllowedOrigins|setAllowedOriginPatterns|addAllowedOrigin|addAllowedOriginPattern)\s*\([^;]*"\*"'
    },

    @{
        Id = "SEC-012"
        Category = "TLS_VALIDATION"
        Priority = "HIGH"
        Pattern = '(?i)\b(?:NoopHostnameVerifier|TrustAllStrategy|InsecureTrustManagerFactory)\b'
    },

    @{
        Id = "SEC-013"
        Category = "PERSONAL_DATA_LOGGING"
        Priority = "MEDIUM"
        Pattern = '(?i)\b(?:log|logger)\s*\.\s*(?:trace|debug|info|warn|error)\s*\(.*\b(?:email|phone|cpf|documentNumber|birthDate|customerName|address)\b'
    },

    @{
        Id = "SEC-014"
        Category = "EXTERNAL_SERVICE_TOKEN"
        Priority = "HIGH"
        Pattern = '(?:ghp_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,}|AKIA[A-Z0-9]{16}|AIza[A-Za-z0-9_-]{35})'
    },

    @{
        Id = "SEC-015"
        Category = "UNQUOTED_CREDENTIAL"
        Priority = "HIGH"
        Pattern = '(?i)^\s*(?:password|secret|api[-_]?key|private[-_]?key|access[-_]?token|refresh[-_]?token|encryption[-_]?key)\s*[:=]\s*[A-Za-z0-9+/=_-]{8,}\s*$'
    }
)

$privacyRules = @(
    @{
        Category = "CUSTOMER_IDENTITY"
        Pattern = '(?i)\b(?:fullName|customerName|firstName|lastName|birthDate|documentNumber|cpf)\b'
    },

    @{
        Category = "CONTACT_INFORMATION"
        Pattern = '(?i)\b(?:email|phoneNumber|phone|mobilePhone|whatsapp|address)\b'
    },

    @{
        Category = "HEALTH_OR_WELLNESS"
        Pattern = '(?i)\b(?:medicalHistory|healthCondition|allergy|allergies|contraindication|contraindications|medicalNotes)\b'
    },

    @{
        Category = "FREE_TEXT_INFORMATION"
        Pattern = '(?i)\b(?:customerNotes|internalNotes|notes|observations|customerMessage)\b'
    },

    @{
        Category = "FINANCIAL_INFORMATION"
        Pattern = '(?i)\b(?:paymentReference|paymentMethod|bankAccount|pixKey|cardNumber|cardHolder)\b'
    },

    @{
        Category = "SECURITY_METADATA"
        Pattern = '(?i)\b(?:ipAddress|clientIp|userAgent|deviceId|sessionId)\b'
    }
)

# ==========================================
# 6. ANALISAR CONTEUDO LOCAL
# ==========================================

$localFindings = New-Object `
    'System.Collections.Generic.List[object]'

$privacyInventory = New-Object `
    'System.Collections.Generic.List[object]'

$skippedFiles = New-Object `
    'System.Collections.Generic.List[object]'

$scannedFiles = 0

foreach ($relativePath in $gitFiles) {

    $normalizedPath = $relativePath.Replace("\", "/")

    if (
        $normalizedPath -match `
        '(^|/)(build|reports|\.gradle|node_modules|\.idea)(/|$)'
    ) {
        continue
    }

    # Evitar que as proprias regras deste
    # script sejam classificadas como secrets.

    if (
        $normalizedPath -match `
        '^scripts/security/'
    ) {
        continue
    }

    $fullPath = Join-Path $root $relativePath

    if (-not (
        Test-Path `
            -LiteralPath $fullPath `
            -PathType Leaf
    )) {
        continue
    }

    $file = Get-Item -LiteralPath $fullPath

    $extension = $file.Extension.ToLowerInvariant()

    $isSpecialFile = (
        $file.Name -match `
        '^(Dockerfile.*|\.env.*|\.gitignore)$'
    )

    if (
        $extension -notin $allowedExtensions `
        -and -not $isSpecialFile
    ) {
        continue
    }

    if ($file.Length -gt 5MB) {

        $skippedFiles.Add(
            [PSCustomObject]@{
                File = $normalizedPath
                Reason = "SIZE_LIMIT"
            }
        )

        continue
    }

    $scope = "OTHER"

    if ($normalizedPath -match '^src/main/') {

        $scope = "MAIN"

    } elseif ($normalizedPath -match '^src/test/') {

        $scope = "TEST"

    } elseif ($normalizedPath -match '^security-audit/') {

        $scope = "AUDIT_TOOLING"

    } elseif ($normalizedPath -match '^\.github/') {

        $scope = "CI_CD"
    }

    try {

        $lines = [System.IO.File]::ReadAllLines(
            $fullPath
        )

    } catch {

        $skippedFiles.Add(
            [PSCustomObject]@{
                File = $normalizedPath
                Reason = "READ_ERROR"
            }
        )

        continue
    }

    $scannedFiles++

    $privacyCounts = @{}

    for (
        $lineIndex = 0;
        $lineIndex -lt $lines.Length;
        $lineIndex++
    ) {

        $line = $lines[$lineIndex]

        foreach ($rule in $rules) {

            if ($line -match $rule.Pattern) {

                # Nao exportar o conteudo da linha.

                $localFindings.Add(
                    [PSCustomObject]@{

                        Rule = $rule.Id

                        Category = $rule.Category

                        Priority = $rule.Priority

                        Scope = $scope

                        File = $normalizedPath

                        Line = $lineIndex + 1

                        TriageStatus = "PENDING"
                    }
                )
            }
        }

        if ($scope -eq "MAIN") {

            foreach ($privacyRule in $privacyRules) {

                if ($line -match $privacyRule.Pattern) {

                    $category = $privacyRule.Category

                    if (
                        -not $privacyCounts.ContainsKey(
                            $category
                        )
                    ) {
                        $privacyCounts[$category] = 0
                    }

                    $privacyCounts[$category]++
                }
            }
        }
    }

    foreach ($category in $privacyCounts.Keys) {

        $privacyInventory.Add(
            [PSCustomObject]@{

                Category = $category

                File = $normalizedPath

                References = $privacyCounts[$category]

                ReviewStatus = "PENDING"
            }
        )
    }
}

$localResults = @(
    $localFindings.ToArray()
)

$privacyResults = @(
    $privacyInventory.ToArray()
)

$skippedResults = @(
    $skippedFiles.ToArray()
)

Save-CsvReport `
    -Path (
        Join-Path `
            $reportDirectory `
            "local-security-findings.csv"
    ) `
    -Data $localResults `
    -Header (
        "Rule,Category,Priority,Scope," +
        "File,Line,TriageStatus"
    )

Save-CsvReport `
    -Path (
        Join-Path `
            $reportDirectory `
            "privacy-inventory.csv"
    ) `
    -Data $privacyResults `
    -Header "Category,File,References,ReviewStatus"

Save-CsvReport `
    -Path (
        Join-Path `
            $reportDirectory `
            "skipped-files.csv"
    ) `
    -Data $skippedResults `
    -Header "File,Reason"

# ==========================================
# 7. RESUMO DOS ACHADOS
# ==========================================

$runtimeFindings = @(
    $osvFindings |
        Where-Object {
            $_.Scopes -match '(^|,)RUNTIME(,|$)'
        }
)

$mainHighPriority = @(
    $localResults |
        Where-Object {
            $_.Scope -eq "MAIN" `
            -and $_.Priority -eq "HIGH"
        }
)

$mainMediumPriority = @(
    $localResults |
        Where-Object {
            $_.Scope -eq "MAIN" `
            -and $_.Priority -eq "MEDIUM"
        }
)

Write-Host ""
Write-Host "=== ACHADOS LOCAIS POR CATEGORIA ==="

$localResults |
    Group-Object Scope, Category |
    Sort-Object Count -Descending |
    Select-Object Count, Name |
    Format-Table -AutoSize

Write-Host ""
Write-Host "=== INVENTARIO DE PRIVACIDADE ==="

$privacyResults |
    Group-Object Category |
    Sort-Object Count -Descending |
    Select-Object Count, Name |
    Format-Table -AutoSize

# ==========================================
# 8. CONSOLIDACAO
# ==========================================

$result = [PSCustomObject]@{

    Checkpoint = $checkpoint

    GitCommit = [string]$gitCommit

    InventorySHA256 = $inventoryHash

    InventoryIntegrityVerified = `
        $inventoryIntegrityVerified

    UniqueDependencyCoordinates = `
        $dependencies.Count

    RuntimeDependencies = `
        $runtimeDependencies.Count

    QueriedDependencies = `
        $queriedDependencies

    OnlineVulnerabilityCheckCompleted = `
        $onlineCheckCompleted

    OnlineVulnerabilityCheckError = `
        $onlineCheckError

    VulnerabilityFindings = `
        $osvFindings.Count

    RuntimeVulnerabilityFindings = `
        $runtimeFindings.Count

    UniqueVulnerabilityIds = @(
        $osvFindings |
            Select-Object `
                -ExpandProperty VulnerabilityId `
                -Unique
    ).Count

    GitFilesEnumerated = `
        $gitFiles.Count

    LocalFilesScanned = `
        $scannedFiles

    LocalFilesSkipped = `
        $skippedResults.Count

    LocalSecurityCandidates = `
        $localResults.Count

    MainHighPriorityCandidates = `
        $mainHighPriority.Count

    MainMediumPriorityCandidates = `
        $mainMediumPriority.Count

    PrivacyInventoryEntries = `
        $privacyResults.Count

    GitHistoryScanned = $false

    IgnoredFilesScanned = $false

    VulnerabilityTriageCompleted = $false

    PrivacyReviewCompleted = $false

    SecurityGateApproved = $false

    TestsExecuted = $false

    SourceCodeModifiedByScript = $false

    DatabaseModifiedByScript = $false

    MigrationsModifiedByScript = $false

    ConsolidatedF6Passed = `
        $previousApproved

    DurationSeconds = [Math]::Round(
        (
            [DateTime]::UtcNow - $startedAt
        ).TotalSeconds,
        2
    )

    ReportDirectory = $reportDirectory
}

Save-JsonReport `
    -Path (
        Join-Path `
            $reportDirectory `
            "security-review-result.json"
    ) `
    -Data $result

# ==========================================
# 9. INTEGRIDADE DAS EVIDENCIAS
# ==========================================

$hashFile = Join-Path `
    $reportDirectory `
    "SHA256SUMS.txt"

$hashLines = @(
    Get-ChildItem `
        -LiteralPath $reportDirectory `
        -File |
        Where-Object {
            $_.FullName -ne $hashFile
        } |
        Sort-Object Name |
        ForEach-Object {

            $hash = Get-FileHash `
                -LiteralPath $_.FullName `
                -Algorithm SHA256

            "$($hash.Hash)  $($_.Name)"
        }
)

[System.IO.File]::WriteAllLines(
    $hashFile,
    [string[]]$hashLines,
    $utf8
)

# ==========================================
# 10. RESULTADO FINAL
# ==========================================

Write-Host ""
Write-Host "=== RESULTADO CONSOLIDADO ===" `
    -ForegroundColor Cyan

$result | Format-List

Write-Host ""
Write-Host "[OK] Relatorios locais gerados." `
    -ForegroundColor Green

if ($onlineCheckCompleted) {

    Write-Host "[OK] Consulta OSV concluida." `
        -ForegroundColor Green

} else {

    Write-Warning (
        "Consulta OSV pendente ou incompleta. " +
        "Nao interpretar zero achados como ausencia de CVEs."
    )
}

Write-Host "[OK] Nenhum conteudo de linha suspeita exportado." `
    -ForegroundColor Green

Write-Host "[OK] Checkpoint F6 mantido em $previousApproved." `
    -ForegroundColor Green

Write-Host "[PENDENTE] Analise de aplicabilidade dos achados." `
    -ForegroundColor Yellow

Write-Host ""
Write-Host "Relatorios: $reportDirectory"