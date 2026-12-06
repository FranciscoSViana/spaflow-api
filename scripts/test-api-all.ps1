[CmdletBinding()]
param(
    [string]$BaseUrl = "http://localhost:8080",

    [string]$TenantA = "4bd0b28a-90ca-477c-ab4f-db72653fc79a",

    [string]$TenantB = "2088ca87-97d5-4c98-8e09-d12d77133b7a",

    [string]$EmailA = "francisco@spaflow.test",

    [string]$EmailB = "admin.homologacao@spaflow.test",

    [string]$SlugA = "spa-da-lu"
)

$ErrorActionPreference = "Stop"

$BaseUrl = $BaseUrl.TrimEnd("/")

$root = Split-Path -Parent $PSScriptRoot

$runId = [Guid]::NewGuid().ToString("N").Substring(0, 12)

$startedAt = Get-Date

$watch = [System.Diagnostics.Stopwatch]::StartNew()

$results = [System.Collections.Generic.List[object]]::new()

$contexts = @{}

# Cookies de refresh mantidos somente em memoria, por sessao HTTP.
$refreshCookies = [System.Collections.Generic.Dictionary[object,string]]::new()

$fixtures = @{}

$createdBookings = [System.Collections.Generic.List[object]]::new()

$reportDirectory = Join-Path `
    $root `
    "reports\api-regression\$runId"

$fatalError = $null

# =========================================================
# 1. FUNCOES DE SUPORTE
# =========================================================

function Write-Section {

    param([string]$Title)

    Write-Host ""
    Write-Host ("=" * 75) -ForegroundColor Cyan
    Write-Host $Title -ForegroundColor Cyan
    Write-Host ("=" * 75) -ForegroundColor Cyan
}

function Add-Result {

    param(
        [string]$Module,
        [string]$Code,
        [string]$Method,
        [string]$Path,
        [string]$Expected,
        [string]$Actual,
        [bool]$Approved,
        [double]$Milliseconds = 0,
        [string]$Description = ""
    )

    $result = [PSCustomObject]@{
        Module       = $Module
        Code         = $Code
        Method       = $Method
        Path         = $Path
        Expected     = $Expected
        Actual       = $Actual
        Approved     = $Approved
        Milliseconds = $Milliseconds
        Description  = $Description
    }

    $results.Add($result)

    $label = if ($Approved) { "OK" } else { "FAIL" }

    $color = if ($Approved) { "Green" } else { "Red" }

    Write-Host `
        "[$label] $Code | $Method $Path | $Actual" `
        -ForegroundColor $color
}

function Assert-Condition {

    param(
        [string]$Module,
        [string]$Code,
        [bool]$Condition,
        [string]$Description
    )

    Add-Result `
        -Module $Module `
        -Code $Code `
        -Method "ASSERT" `
        -Path "-" `
        -Expected "True" `
        -Actual ([string]$Condition) `
        -Approved $Condition `
        -Description $Description

    if (-not $Condition) {

        throw "Validacao funcional reprovada: $Code"
    }
}

function Invoke-Api {

    param(
        [string]$Method = "GET",

        [Parameter(Mandatory)]
        [string]$Path,

        [hashtable]$Headers = @{},

        [object]$Body,

        [Microsoft.PowerShell.Commands.WebRequestSession]
        $Session
    )

    $timer = [System.Diagnostics.Stopwatch]::StartNew()

    $requestHeaders = @{}

    foreach ($key in $Headers.Keys) {

        $requestHeaders[$key] = $Headers[$key]
    }

    if (-not $requestHeaders.ContainsKey("Accept")) {

        $requestHeaders["Accept"] = "application/json"
    }

    $parameters = @{
        Uri                = "$BaseUrl$Path"
        Method             = $Method
        Headers            = $requestHeaders
        SkipHttpErrorCheck = $true
        TimeoutSec         = 30
        MaximumRedirection = 0
    }

    if ($null -ne $Session) {

        $parameters.WebSession = $Session

        # Apenas no harness HTTP local: preservar o cookie Secure original
        # e criar uma copia de transporte para refresh/logout.
        if ($Path -in @("/api/v1/auth/refresh", "/api/v1/auth/logout") -and
            $refreshCookies.ContainsKey($Session)) {

            if ($BaseUrl -notmatch '^http://(localhost|127\.0\.0\.1)(:\d+)?$') {
                throw "Transporte de teste permitido apenas em loopback."
            }

            $cookie = [System.Net.Cookie]::new(
                "spaflow_refresh", $refreshCookies[$Session], "/api/v1/auth"
            )
            $cookie.HttpOnly = $true
            $cookie.Secure = $false
            $Session.Cookies.Add([uri]$BaseUrl, $cookie)
        }
    }

    if ($null -ne $Body) {

        $parameters.ContentType = "application/json"

        $parameters.Body = ConvertTo-Json `
            -InputObject $Body `
            -Depth 30 `
            -Compress
    }

    try {

        $response = Invoke-WebRequest @parameters

        if ($null -ne $Session -and $Path -in @(
            "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout"
        )) {
            $status = [int]$response.StatusCode
            if ($status -eq 200 -and $Path -ne "/api/v1/auth/logout") {
                $value = $null
                foreach ($header in @($response.Headers["Set-Cookie"])) {
                    if ([string]$header -match '(?:^|,\s*)spaflow_refresh=([^; ,]+)') {
                        $value = $Matches[1]
                        break
                    }
                }
                if ([string]::IsNullOrWhiteSpace($value)) {
                    throw "Resposta de autenticacao sem cookie de refresh."
                }
                if ($Path -eq "/api/v1/auth/refresh" -and
                    $refreshCookies.ContainsKey($Session) -and
                    $refreshCookies[$Session] -ceq $value) {
                    throw "Refresh nao rotacionou o cookie."
                }
                $refreshCookies[$Session] = $value
            }
            # Apos logout, manter o valor apenas para provar que o token
            # revogado e rejeitado pelo servidor (nao apenas cookie ausente).
        }

        $rawContent = ""

        if ($response.Content -is [byte[]]) {

            $rawContent = [System.Text.Encoding]::UTF8.GetString(
                $response.Content
            )

        } elseif ($null -ne $response.Content) {

            $rawContent = [string]$response.Content
        }

        $parsedBody = $null

        if (-not [string]::IsNullOrWhiteSpace($rawContent)) {

            try {

                $parsedBody = ConvertFrom-Json `
                    -InputObject $rawContent `
                    -Depth 100 `
                    -NoEnumerate `
                    -DateKind String `
                    -ErrorAction Stop

            } catch {

                $parsedBody = $rawContent
            }
        }

        $timer.Stop()

        return [PSCustomObject]@{
            Status       = [int]$response.StatusCode
            Body         = $parsedBody
            RawBody      = $rawContent
            ContentType  = (
                $response.Headers["Content-Type"] -join ","
            )
            Headers      = $response.Headers
            Milliseconds = [math]::Round(
                $timer.Elapsed.TotalMilliseconds,
                2
            )
        }

    } finally {

        if ($null -ne $Session -and $Path -in @(
            "/api/v1/auth/refresh", "/api/v1/auth/logout"
        )) {
            $expired = [System.Net.Cookie]::new(
                "spaflow_refresh", "", "/api/v1/auth"
            )
            $expired.Expired = $true
            $Session.Cookies.Add([uri]$BaseUrl, $expired)
        }
        $timer.Stop()
    }
}

function Test-Api {

    param(
        [string]$Module,
        [string]$Code,
        [string]$Method = "GET",
        [string]$Path,
        [int[]]$Expected = @(200),
        [hashtable]$Headers = @{},
        [object]$Body,

        [Microsoft.PowerShell.Commands.WebRequestSession]
        $Session,

        [switch]$ContinueOnFailure
    )

    try {

        $response = Invoke-Api `
            -Method $Method `
            -Path $Path `
            -Headers $Headers `
            -Body $Body `
            -Session $Session

    } catch {

        Add-Result `
            -Module $Module `
            -Code $Code `
            -Method $Method `
            -Path $Path `
            -Expected ($Expected -join ",") `
            -Actual "TRANSPORT_ERROR" `
            -Approved $false

        throw "Falha de comunicacao em $Code"
    }

    $approved = $response.Status -in $Expected

    Add-Result `
        -Module $Module `
        -Code $Code `
        -Method $Method `
        -Path $Path `
        -Expected ($Expected -join ",") `
        -Actual ([string]$response.Status) `
        -Approved $approved `
        -Milliseconds $response.Milliseconds

    if (-not $approved -and -not $ContinueOnFailure) {

        throw "Resposta HTTP inesperada em $Code"
    }

    return $response
}

function Get-JwtClaims {

    param([string]$Token)

    $parts = $Token.Split(".")

    if ($parts.Count -ne 3) {

        throw "JWT invalido."
    }

    $payload = $parts[1].
        Replace("-", "+").
        Replace("_", "/")

    while ($payload.Length % 4 -ne 0) {

        $payload += "="
    }

    $json = [System.Text.Encoding]::UTF8.GetString(
        [Convert]::FromBase64String($payload)
    )

    return $json | ConvertFrom-Json
}

function Get-CsrfHeaders {

    param(
        [Microsoft.PowerShell.Commands.WebRequestSession]
        $Session
    )

    $response = Invoke-Api `
        -Path "/api/v1/auth/csrf" `
        -Session $Session

    if (
        $response.Status -ne 200 -or
        -not $response.Body.token -or
        -not $response.Body.headerName
    ) {

        throw "Nao foi possivel obter CSRF."
    }

    $headers = @{}

    $headers[[string]$response.Body.headerName] =
        [string]$response.Body.token

    return $headers
}

function Connect-Tenant {

    param(
        [string]$Label,
        [string]$TenantId,
        [string]$Email
    )

    $session = [Microsoft.PowerShell.Commands.WebRequestSession]::new()

    $csrf = Test-Api `
        -Module "identity" `
        -Code "AUTH-$Label-CSRF" `
        -Path "/api/v1/auth/csrf" `
        -Session $session

    $csrfHeaders = @{}

    $csrfHeaders[[string]$csrf.Body.headerName] =
        [string]$csrf.Body.token

    $securePassword = Read-Host `
        "Senha do tenant $Label ($Email)" `
        -AsSecureString

    try {

        $credential = [PSCredential]::new(
            $Email,
            $securePassword
        )

        $login = Test-Api `
            -Module "identity" `
            -Code "AUTH-$Label-LOGIN" `
            -Method "POST" `
            -Path "/api/v1/auth/login" `
            -Headers $csrfHeaders `
            -Session $session `
            -Body @{
                email    = $Email
                password = $credential.GetNetworkCredential().Password
                tenantId = $TenantId
            }

    } finally {

        $credential = $null
        $securePassword.Dispose()
    }

    $token = [string]$login.Body.accessToken

    $claims = Get-JwtClaims $token

    Assert-Condition `
        -Module "identity" `
        -Code "AUTH-$Label-TENANT" `
        -Condition ($claims.tenant_id -eq $TenantId) `
        -Description "JWT pertence ao tenant autenticado."

    Assert-Condition `
        -Module "identity" `
        -Code "AUTH-$Label-ROLE" `
        -Condition ($claims.role -eq "TENANT_OWNER") `
        -Description "Usuario possui role TENANT_OWNER."

    return @{
        Label    = $Label
        TenantId = $TenantId
        Email    = $Email
        Session  = $session
        Token    = $token
        Headers  = @{
            Authorization = "Bearer $token"
        }
    }
}

function Get-TenantHeaders {

    param([hashtable]$Context)

    $claims = Get-JwtClaims $Context.Token

    $now = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()

    if (([long]$claims.exp - $now) -lt 90) {

        $csrf = Get-CsrfHeaders $Context.Session

        $refresh = Test-Api `
            -Module "identity" `
            -Code "AUTH-$($Context.Label)-AUTO-REFRESH" `
            -Method "POST" `
            -Path "/api/v1/auth/refresh" `
            -Headers $csrf `
            -Session $Context.Session

        $token = [string]$refresh.Body.accessToken

        $newClaims = Get-JwtClaims $token

        if ($newClaims.tenant_id -ne $Context.TenantId -or
            $newClaims.sub -ne $claims.sub -or
            $newClaims.role -ne $claims.role) {

            throw "Refresh retornou tenant incorreto."
        }

        $Context.Token = $token

        $Context.Headers = @{
            Authorization = "Bearer $token"
        }
    }

    return $Context.Headers
}

function Get-Items {

    param([object]$Body)

    if ($null -eq $Body) {

        return
    }

    if ($Body.PSObject.Properties.Name -contains "content") {

        return $Body.content
    }

    return $Body
}

# =========================================================
# 2. CRIACAO DE FIXTURES
# =========================================================

function New-TenantFixture {

    param([hashtable]$Context)

    $label = $Context.Label

    $headers = Get-TenantHeaders $Context

    $categoryBody = @{
        name        = "API-TEST-$runId-$label"
        description = "Categoria de regressao HTTP"
    }

    $category = Test-Api `
        -Module "catalog" `
        -Code "$label-CATEGORY-CREATE" `
        -Method "POST" `
        -Path "/api/v1/service-categories" `
        -Headers $headers `
        -Body $categoryBody `
        -Expected @(201)

    $categoryId = [string]$category.Body.id

    $serviceBody = @{
        categoryId          = $categoryId
        name                = "Massagem API $runId $label"
        description         = "Servico de homologacao"
        durationMinutes     = 60
        bufferBeforeMinutes = 0
        bufferAfterMinutes  = 0
        price               = 150.00
    }

    $service = Test-Api `
        -Module "catalog" `
        -Code "$label-SERVICE-CREATE" `
        -Method "POST" `
        -Path "/api/v1/services" `
        -Headers $headers `
        -Body $serviceBody `
        -Expected @(201)

    $serviceId = [string]$service.Body.id

    $professionalBody = @{
        fullName  = "Profissional API $runId $label"
        email     = "professional-$runId-$label@spaflow.test"
        phone     = $null
        biography = "Profissional de homologacao"
    }

    $professional = Test-Api `
        -Module "professional" `
        -Code "$label-PROFESSIONAL-CREATE" `
        -Method "POST" `
        -Path "/api/v1/professionals" `
        -Headers $headers `
        -Body $professionalBody `
        -Expected @(201)

    $professionalId = [string]$professional.Body.id

    # Numero sintetico de homologacao: 14 digitos, dentro do contrato
    # do dominio (10 a 15 digitos). Nao utilizar para envio de mensagens.
    # 12 digitos aleatorios reduzem drasticamente colisoes entre execucoes.
    $phoneSuffix = -join (1..12 | ForEach-Object {
        [System.Security.Cryptography.RandomNumberGenerator]::GetInt32(0, 10)
    })

    $customerBody = @{
        fullName = "Cliente API $runId $label"
        phone    = "+99$phoneSuffix"
        email    = "customer-$runId-$label@spaflow.test"
        notes    = "Cliente de regressao HTTP"
    }

    $customer = Test-Api `
        -Module "customer" `
        -Code "$label-CUSTOMER-CREATE" `
        -Method "POST" `
        -Path "/api/v1/customers" `
        -Headers $headers `
        -Body $customerBody `
        -Expected @(201)

    $customerId = [string]$customer.Body.id

    foreach ($id in @(
        $categoryId,
        $serviceId,
        $professionalId,
        $customerId
    )) {

        $parsed = [Guid]::Empty

        if (-not [Guid]::TryParse($id, [ref]$parsed)) {

            throw "Fixture retornou identificador invalido."
        }
    }

    $null = Test-Api `
        -Module "professional" `
        -Code "$label-ASSOCIATION-CREATE" `
        -Method "POST" `
        -Path "/api/v1/professionals/$professionalId/services" `
        -Headers $headers `
        -Expected @(201) `
        -Body @{
            serviceId             = $serviceId
            customPrice           = $null
            customDurationMinutes = $null
        }

    return @{
        CategoryId       = $categoryId
        ServiceId        = $serviceId
        ProfessionalId   = $professionalId
        CustomerId       = $customerId
        CustomerBody     = $customerBody
        ServiceBody      = $serviceBody
        ProfessionalBody = $professionalBody
    }
}

# =========================================================
# 3. CRUD, STATUS E VISIBILIDADE
# =========================================================

function Test-TenantCatalog {

    param(
        [hashtable]$Context,
        [hashtable]$Fixture
    )

    $label = $Context.Label

    $headers = Get-TenantHeaders $Context

    $customerId = $Fixture.CustomerId
    $professionalId = $Fixture.ProfessionalId
    $serviceId = $Fixture.ServiceId

    foreach ($resource in @(
        "customers",
        "professionals",
        "services",
        "service-categories"
    )) {

        $null = Test-Api `
            -Module "catalog" `
            -Code "$label-LIST-$resource" `
            -Path "/api/v1/$resource" `
            -Headers $headers
    }

    foreach ($resource in @(
        @{
            Name = "customers"
            Id   = $customerId
        },
        @{
            Name = "professionals"
            Id   = $professionalId
        },
        @{
            Name = "services"
            Id   = $serviceId
        }
    )) {

        $response = Test-Api `
            -Module "catalog" `
            -Code "$label-GET-$($resource.Name)" `
            -Path "/api/v1/$($resource.Name)/$($resource.Id)" `
            -Headers $headers

        Assert-Condition `
            -Module "catalog" `
            -Code "$label-ID-$($resource.Name)" `
            -Condition ($response.Body.id -eq $resource.Id) `
            -Description "Identificador retornado corretamente."
    }

    $Fixture.CustomerBody.notes = "Atualizado pela regressao $runId"

    $null = Test-Api `
        -Module "customer" `
        -Code "$label-CUSTOMER-UPDATE" `
        -Method "PUT" `
        -Path "/api/v1/customers/$customerId" `
        -Headers $headers `
        -Body $Fixture.CustomerBody

    $Fixture.ProfessionalBody.biography =
        "Biografia atualizada $runId"

    $null = Test-Api `
        -Module "professional" `
        -Code "$label-PROFESSIONAL-UPDATE" `
        -Method "PUT" `
        -Path "/api/v1/professionals/$professionalId" `
        -Headers $headers `
        -Body $Fixture.ProfessionalBody

    $Fixture.ServiceBody.price = 175.00

    $null = Test-Api `
        -Module "catalog" `
        -Code "$label-SERVICE-UPDATE" `
        -Method "PUT" `
        -Path "/api/v1/services/$serviceId" `
        -Headers $headers `
        -Body $Fixture.ServiceBody

    $persisted = Test-Api `
        -Module "catalog" `
        -Code "$label-SERVICE-PERSISTED" `
        -Path "/api/v1/services/$serviceId" `
        -Headers $headers

    Assert-Condition `
        -Module "catalog" `
        -Code "$label-SERVICE-PRICE" `
        -Condition ([decimal]$persisted.Body.price -eq 175.00) `
        -Description "Novo preco persistido."

    foreach ($resource in @(
        @{ Name = "services"; Id = $serviceId },
        @{ Name = "professionals"; Id = $professionalId }
    )) {

        $path = "/api/v1/$($resource.Name)/$($resource.Id)"

        foreach ($status in @("INACTIVE", "ACTIVE")) {

            $response = Test-Api `
                -Module "catalog" `
                -Code "$label-$($resource.Name)-$status" `
                -Method "PATCH" `
                -Path "$path/status" `
                -Headers $headers `
                -Body @{ status = $status }

            Assert-Condition `
                -Module "catalog" `
                -Code "$label-STATUS-$($resource.Name)-$status" `
                -Condition ($response.Body.status -eq $status) `
                -Description "Status alterado corretamente."
        }

        foreach ($visible in @($false, $true)) {

            $response = Test-Api `
                -Module "catalog" `
                -Code "$label-$($resource.Name)-VISIBLE-$visible" `
                -Method "PATCH" `
                -Path "$path/visibility" `
                -Headers $headers `
                -Body @{ publicVisible = $visible }

            Assert-Condition `
                -Module "catalog" `
                -Code "$label-VISIBILITY-$($resource.Name)-$visible" `
                -Condition ($response.Body.publicVisible -eq $visible) `
                -Description "Visibilidade alterada corretamente."
        }
    }

    $associationPath =
        "/api/v1/professionals/$professionalId/services"

    $null = Test-Api `
        -Module "professional" `
        -Code "$label-ASSOCIATION-DELETE" `
        -Method "DELETE" `
        -Path "$associationPath/$serviceId" `
        -Headers $headers `
        -Expected @(204)

    $associations = Test-Api `
        -Module "professional" `
        -Code "$label-ASSOCIATION-REMOVED" `
        -Path $associationPath `
        -Headers $headers

    $remaining = @(Get-Items $associations.Body)

    Assert-Condition `
        -Module "professional" `
        -Code "$label-ASSOCIATION-ABSENT" `
        -Condition ($serviceId -notin $remaining.serviceId) `
        -Description "Associacao removida."

    $null = Test-Api `
        -Module "professional" `
        -Code "$label-ASSOCIATION-RESTORE" `
        -Method "POST" `
        -Path $associationPath `
        -Headers $headers `
        -Expected @(201) `
        -Body @{
            serviceId             = $serviceId
            customPrice           = $null
            customDurationMinutes = $null
        }
}

# =========================================================
# 4. DISPONIBILIDADE
# =========================================================

function Get-AvailableSlots {

    param(
        [hashtable]$Context,
        [hashtable]$Fixture,
        [string]$Date,
        [string]$Code
    )

    $professionalId = $Fixture.ProfessionalId

    $path = "/api/v1/availability/slots" +
        "?professionalId=$professionalId" +
        "&date=$Date" +
        "&durationMinutes=60" +
        "&bufferBeforeMinutes=0" +
        "&bufferAfterMinutes=0" +
        "&stepMinutes=30"

    $response = Test-Api `
        -Module "availability" `
        -Code $Code `
        -Path $path `
        -Headers (Get-TenantHeaders $Context)

    return Get-Items $response.Body
}

function Initialize-Availability {

    param(
        [hashtable]$Context,
        [hashtable]$Fixture
    )

    $label = $Context.Label

    $headers = Get-TenantHeaders $Context

    $professionalId = $Fixture.ProfessionalId

    $selectedDate = $null

    # Reutiliza o horario do estabelecimento.
    # Nao altera horarios gerais existentes.

    for ($offset = 7; $offset -le 28; $offset++) {

        $date = (Get-Date).Date.AddDays($offset)

        $day = $date.DayOfWeek.ToString().ToUpperInvariant()

        $response = Test-Api `
            -Module "availability" `
            -Code "$label-WEEKLY-SPA-$offset" `
            -Path "/api/v1/availability/weekly-hours?dayOfWeek=$day" `
            -Headers $headers

        $hours = @(
            (Get-Items $response.Body) |
                Where-Object { $null -eq $_.professionalId }
        )

        if ($hours.Count -eq 0) {

            continue
        }

        foreach ($hour in $hours) {

            $null = Test-Api `
                -Module "availability" `
                -Code "$label-WEEKLY-PROF-$offset-$($hour.id)" `
                -Method "POST" `
                -Path "/api/v1/availability/weekly-hours" `
                -Headers $headers `
                -Expected @(201) `
                -Body @{
                    professionalId = $professionalId
                    dayOfWeek      = $day
                    start          = $hour.start
                    end            = $hour.end
                }
        }

        $selectedDate = $date.ToString("yyyy-MM-dd")

        break
    }

    if (-not $selectedDate) {

        throw "Tenant $label nao possui horario geral cadastrado."
    }

    $Fixture.Date = $selectedDate

    $from = [DateTimeOffset]::Parse(
        "${selectedDate}T00:00:00-03:00"
    ).ToUniversalTime()

    $to = $from.AddDays(1)

    $fromText = [Uri]::EscapeDataString(
        $from.ToString("o")
    )

    $toText = [Uri]::EscapeDataString(
        $to.ToString("o")
    )

    $null = Test-Api `
        -Module "availability" `
        -Code "$label-BLOCKS-GENERAL" `
        -Path "/api/v1/availability/blocks?from=$fromText&to=$toText" `
        -Headers $headers

    $slots = @(
        Get-AvailableSlots `
            -Context $Context `
            -Fixture $Fixture `
            -Date $selectedDate `
            -Code "$label-SLOTS-INITIAL"
    )

    Assert-Condition `
        -Module "availability" `
        -Code "$label-SLOTS-EXIST" `
        -Condition ($slots.Count -gt 0) `
        -Description "Existem horarios disponiveis."

    $first = $slots[0]

    $null = Test-Api `
        -Module "availability" `
        -Code "$label-BLOCK-CREATE" `
        -Method "POST" `
        -Path "/api/v1/availability/blocks" `
        -Headers $headers `
        -Expected @(201) `
        -Body @{
            professionalId = $professionalId
            start          = $first.start
            end            = $first.end
            reason         = "Regressao API $runId"
        }

    $after = @(
        Get-AvailableSlots `
            -Context $Context `
            -Fixture $Fixture `
            -Date $selectedDate `
            -Code "$label-SLOTS-AFTER-BLOCK"
    )

    $blockedStart = [DateTimeOffset]::Parse(
        [string]$first.start
    )

    $blockedEnd = [DateTimeOffset]::Parse(
        [string]$first.end
    )

    $overlaps = @(
        $after | Where-Object {

            [DateTimeOffset]::Parse([string]$_.start) -lt $blockedEnd -and
            [DateTimeOffset]::Parse([string]$_.end) -gt $blockedStart
        }
    )

    Assert-Condition `
        -Module "availability" `
        -Code "$label-BLOCK-PROTECTION" `
        -Condition ($overlaps.Count -eq 0) `
        -Description "Bloqueio retirou horarios conflitantes."
}

# =========================================================
# 5. AGENDAMENTOS ADMINISTRATIVOS
# =========================================================

function New-TestBooking {

    param(
        [hashtable]$Context,
        [hashtable]$Fixture,
        [string]$Scenario
    )

    $label = $Context.Label

    $slots = @(
        Get-AvailableSlots `
            -Context $Context `
            -Fixture $Fixture `
            -Date $Fixture.Date `
            -Code "$label-$Scenario-SLOTS"
    )

    if ($slots.Count -eq 0) {

        throw "Sem slots para o cenario $Scenario."
    }

    $headers = (Get-TenantHeaders $Context).Clone()

    $headers["Idempotency-Key"] =
        "api-$runId-$label-$Scenario"

    $body = @{
        customerId        = $Fixture.CustomerId
        professionalId    = $Fixture.ProfessionalId
        serviceId         = $Fixture.ServiceId
        start             = $slots[0].start
        customerMessage   = "API regression $runId $Scenario"
        overrideRequested = $false
    }

    $created = Test-Api `
        -Module "booking" `
        -Code "$label-$Scenario-CREATE" `
        -Method "POST" `
        -Path "/api/v1/bookings" `
        -Headers $headers `
        -Body $body `
        -Expected @(201)

    $bookingId = [string]$created.Body.id

    $createdBookings.Add(@{
        Tenant = $label
        Id     = $bookingId
    })

    Assert-Condition `
        -Module "booking" `
        -Code "$label-$Scenario-PENDING" `
        -Condition ($created.Body.status -eq "PENDING_CONFIRMATION") `
        -Description "Status inicial correto."

    $replay = Test-Api `
        -Module "idempotency" `
        -Code "$label-$Scenario-REPLAY" `
        -Method "POST" `
        -Path "/api/v1/bookings" `
        -Headers $headers `
        -Body $body `
        -Expected @(200)

    Assert-Condition `
        -Module "idempotency" `
        -Code "$label-$Scenario-SAME-ID" `
        -Condition ($replay.Body.id -eq $bookingId) `
        -Description "Repeticao nao criou novo agendamento."

    return $created.Body
}

function Test-BookingFlow {

    param(
        [hashtable]$Context,
        [hashtable]$Fixture
    )

    $label = $Context.Label

    $booking = New-TestBooking `
        -Context $Context `
        -Fixture $Fixture `
        -Scenario "LIFECYCLE"

    $bookingId = [string]$booking.id

    $Fixture.BookingId = $bookingId

    $headers = Get-TenantHeaders $Context

    $confirmed = Test-Api `
        -Module "booking" `
        -Code "$label-BOOKING-CONFIRM" `
        -Method "PATCH" `
        -Path "/api/v1/bookings/$bookingId/confirm" `
        -Headers $headers

    Assert-Condition `
        -Module "booking" `
        -Code "$label-BOOKING-CONFIRMED" `
        -Condition ($confirmed.Body.status -eq "CONFIRMED") `
        -Description "Confirmacao realizada."

    $slots = @(
        Get-AvailableSlots `
            -Context $Context `
            -Fixture $Fixture `
            -Date $Fixture.Date `
            -Code "$label-BOOKING-RESCHEDULE-SLOTS"
    )

    if ($slots.Count -eq 0) {

        throw "Nao existe slot para reagendamento."
    }

    $rescheduled = Test-Api `
        -Module "booking" `
        -Code "$label-BOOKING-RESCHEDULE" `
        -Method "PATCH" `
        -Path "/api/v1/bookings/$bookingId/reschedule" `
        -Headers $headers `
        -Body @{
            start             = $slots[0].start
            reason            = "Regressao API $runId"
            overrideRequested = $false
        }

    Assert-Condition `
        -Module "booking" `
        -Code "$label-BOOKING-REVISION" `
        -Condition (
            [long]$rescheduled.Body.scheduleRevision -eq
            ([long]$confirmed.Body.scheduleRevision + 1)
        ) `
        -Description "Revisao incrementada."

    $persisted = Test-Api `
        -Module "booking" `
        -Code "$label-BOOKING-GET" `
        -Path "/api/v1/bookings/$bookingId" `
        -Headers $headers

    Assert-Condition `
        -Module "booking" `
        -Code "$label-BOOKING-PERSISTENCE" `
        -Condition (
            $persisted.Body.id -eq $bookingId -and
            $persisted.Body.tenantId -eq $Context.TenantId -and
            [DateTimeOffset]::Parse(
                [string]$persisted.Body.start
            ) -eq [DateTimeOffset]::Parse(
                [string]$rescheduled.Body.start
            )
        ) `
        -Description "Agendamento persistido corretamente."

    $null = Test-Api `
        -Module "booking" `
        -Code "$label-BOOKING-LIST" `
        -Path "/api/v1/bookings?professionalId=$($Fixture.ProfessionalId)" `
        -Headers $headers

    $history = Test-Api `
        -Module "booking" `
        -Code "$label-BOOKING-HISTORY" `
        -Path "/api/v1/bookings/$bookingId/history" `
        -Headers $headers

    $events = @(Get-Items $history.Body)

    Assert-Condition `
        -Module "booking" `
        -Code "$label-BOOKING-AUDIT" `
        -Condition (
            "PENDING_CONFIRMATION" -in $events.newStatus -and
            "CONFIRMED" -in $events.newStatus
        ) `
        -Description "Historico de criacao e confirmacao."

    $cancelled = Test-Api `
        -Module "booking" `
        -Code "$label-BOOKING-CANCEL" `
        -Method "PATCH" `
        -Path "/api/v1/bookings/$bookingId/cancel" `
        -Headers $headers

    Assert-Condition `
        -Module "booking" `
        -Code "$label-BOOKING-CANCELLED" `
        -Condition ($cancelled.Body.status -eq "CANCELLED") `
        -Description "Cancelamento realizado."
}

# =========================================================
# 6. ISOLAMENTO MULTI-TENANT
# =========================================================

function Test-CrossTenant {

    param(
        [hashtable]$Context,
        [hashtable]$ForeignFixture
    )

    $label = $Context.Label

    $headers = Get-TenantHeaders $Context

    $paths = @(
        "/api/v1/customers/$($ForeignFixture.CustomerId)",
        "/api/v1/professionals/$($ForeignFixture.ProfessionalId)",
        "/api/v1/services/$($ForeignFixture.ServiceId)",
        "/api/v1/professionals/$($ForeignFixture.ProfessionalId)/services",
        "/api/v1/bookings/$($ForeignFixture.BookingId)",
        "/api/v1/bookings/$($ForeignFixture.BookingId)/history"
    )

    $index = 0

    foreach ($path in $paths) {

        $index++

        $null = Test-Api `
            -Module "multi-tenant" `
            -Code "$label-CROSS-READ-$index" `
            -Path $path `
            -Headers $headers `
            -Expected @(404) `
            -ContinueOnFailure
    }

    foreach ($action in @(
        "confirm",
        "cancel",
        "complete",
        "no-show"
    )) {

        $null = Test-Api `
            -Module "multi-tenant" `
            -Code "$label-CROSS-$action" `
            -Method "PATCH" `
            -Path "/api/v1/bookings/$($ForeignFixture.BookingId)/$action" `
            -Headers $headers `
            -Expected @(404) `
            -ContinueOnFailure
    }

    $null = Test-Api `
        -Module "multi-tenant" `
        -Code "$label-CROSS-SERVICE-VISIBILITY" `
        -Method "PATCH" `
        -Path "/api/v1/services/$($ForeignFixture.ServiceId)/visibility" `
        -Headers $headers `
        -Body @{ publicVisible = $false } `
        -Expected @(404) `
        -ContinueOnFailure

    $null = Test-Api `
        -Module "multi-tenant" `
        -Code "$label-CROSS-PROFESSIONAL-STATUS" `
        -Method "PATCH" `
        -Path "/api/v1/professionals/$($ForeignFixture.ProfessionalId)/status" `
        -Headers $headers `
        -Body @{ status = "INACTIVE" } `
        -Expected @(404) `
        -ContinueOnFailure
}

# =========================================================
# 7. PORTAL PUBLICO
# =========================================================

function Test-PublicPortal {

    param([hashtable]$Fixture)

    $publicPath = "/api/v1/public/$SlugA"

    # =====================================================
    # TENANT PUBLICO
    # =====================================================

    $null = Test-Api `
        -Module "public" `
        -Code "PUBLIC-TENANT" `
        -Path $publicPath

    # =====================================================
    # CATALOGO PUBLICO
    # =====================================================

    $services = Test-Api `
        -Module "public" `
        -Code "PUBLIC-SERVICES" `
        -Path "$publicPath/services"

    $serviceItems = @(Get-Items $services.Body)

    Assert-Condition `
        -Module "public" `
        -Code "PUBLIC-SERVICE-VISIBLE" `
        -Condition ($Fixture.ServiceId -in $serviceItems.id) `
        -Description "Servico publicado aparece no catalogo."

    # =====================================================
    # PROFISSIONAIS PUBLICOS
    # =====================================================

    $professionals = Test-Api `
        -Module "public" `
        -Code "PUBLIC-PROFESSIONALS" `
        -Path (
            "$publicPath/professionals" +
            "?serviceId=$($Fixture.ServiceId)"
        )

    $professionalItems = @(
        Get-Items $professionals.Body
    )

    Assert-Condition `
        -Module "public" `
        -Code "PUBLIC-PROFESSIONAL-VISIBLE" `
        -Condition (
            $Fixture.ProfessionalId -in $professionalItems.id
        ) `
        -Description "Profissional vinculado aparece no catalogo."

    # =====================================================
    # PARAMETRO OBRIGATORIO
    # =====================================================

    $null = Test-Api `
        -Module "public" `
        -Code "PUBLIC-PROFESSIONALS-MISSING-SERVICE" `
        -Path "$publicPath/professionals" `
        -Expected @(400)

    # =====================================================
    # DISPONIBILIDADE PUBLICA
    # =====================================================

    $null = Test-Api `
        -Module "public" `
        -Code "PUBLIC-AVAILABILITY" `
        -Path (
            "$publicPath/availability" +
            "?serviceId=$($Fixture.ServiceId)" +
            "&professionalId=$($Fixture.ProfessionalId)" +
            "&date=$($Fixture.Date)"
        )

    # =====================================================
    # TENANT INEXISTENTE
    # =====================================================

    $null = Test-Api `
        -Module "public" `
        -Code "PUBLIC-UNKNOWN-TENANT" `
        -Path "/api/v1/public/nonexistent-$runId" `
        -Expected @(404)
}

# =========================================================
# 8. EXECUCAO PRINCIPAL
# =========================================================

try {

    if ($PSVersionTable.PSVersion.Major -lt 7) {

        throw "Utilize PowerShell 7."
    }

    if (
        $BaseUrl -notmatch
        '^http://(localhost|127\.0\.0\.1)(:\d+)?$'
    ) {

        throw "Execucao permitida somente em localhost."
    }

    if (
        [Guid]$TenantA -eq [Guid]$TenantB -or
        [Guid]$TenantA -eq [Guid]::Empty -or
        [Guid]$TenantB -eq [Guid]::Empty
    ) {

        throw "Tenants de homologacao invalidos."
    }

    New-Item `
        -ItemType Directory `
        -Path $reportDirectory `
        -Force |
        Out-Null

    Write-Section "SPAFLOW - REGRESSAO FUNCIONAL HTTP"

    Write-Host "Run ID: $runId"
    Write-Host "Backend: $BaseUrl"

    $health = Test-Api `
        -Module "infrastructure" `
        -Code "HEALTH-01" `
        -Path "/actuator/health"

    $healthStatus = $null

    if ($null -ne $health.Body) {

        $healthStatus = [string]$health.Body.status
    }

    Write-Host "HTTP Status: $($health.Status)"
    Write-Host "Content-Type: $($health.ContentType)"
    Write-Host "Application Status: $healthStatus"

    if ($healthStatus -ne "UP") {

        Write-Host "Health response:" -ForegroundColor Yellow

        Write-Host $health.RawBody
    }

    Assert-Condition `
        -Module "infrastructure" `
        -Code "HEALTH-02" `
        -Condition ($healthStatus -eq "UP") `
        -Description "Backend operacional."

    Write-Host ""
    Write-Host "ATENCAO: o script cria dados no banco local." `
        -ForegroundColor Yellow

    $confirmation = Read-Host `
        "Confirme que o banco e exclusivamente de homologacao (SIM)"

    if ($confirmation -cne "SIM") {

        throw "Execucao cancelada."
    }

    Write-Section "AUTENTICACAO"

    $contexts["A"] = Connect-Tenant `
        -Label "A" `
        -TenantId $TenantA `
        -Email $EmailA

    $contexts["B"] = Connect-Tenant `
        -Label "B" `
        -TenantId $TenantB `
        -Email $EmailB

    Write-Section "ENDPOINTS SEM AUTENTICACAO"

    foreach ($resource in @(
        "customers",
        "professionals",
        "services",
        "service-categories",
        "bookings"
    )) {

        $null = Test-Api `
            -Module "security" `
            -Code "ANONYMOUS-$resource" `
            -Path "/api/v1/$resource" `
            -Expected @(401) `
            -ContinueOnFailure
    }

    foreach ($label in @("A", "B")) {

        Write-Section "TENANT $label - CADASTROS"

        $context = $contexts[$label]

        $fixture = New-TenantFixture $context

        $fixtures[$label] = $fixture

        Test-TenantCatalog `
            -Context $context `
            -Fixture $fixture

        Write-Section "TENANT $label - DISPONIBILIDADE"

        Initialize-Availability `
            -Context $context `
            -Fixture $fixture

        Write-Section "TENANT $label - AGENDAMENTOS"

        Test-BookingFlow `
            -Context $context `
            -Fixture $fixture
    }

    Write-Section "ISOLAMENTO MULTI-TENANT"

    Test-CrossTenant `
        -Context $contexts["A"] `
        -ForeignFixture $fixtures["B"]

    Test-CrossTenant `
        -Context $contexts["B"] `
        -ForeignFixture $fixtures["A"]

    Write-Section "PORTAL PUBLICO"

    Test-PublicPortal `
        -Fixture $fixtures["A"]

    Write-Section "REFRESH E LOGOUT"

    foreach ($label in @("A", "B")) {

        $context = $contexts[$label]

        $csrf = Get-CsrfHeaders $context.Session

        $refresh = Test-Api `
            -Module "identity" `
            -Code "AUTH-$label-REFRESH" `
            -Method "POST" `
            -Path "/api/v1/auth/refresh" `
            -Headers $csrf `
            -Session $context.Session

        $claims = Get-JwtClaims $refresh.Body.accessToken

        Assert-Condition `
            -Module "identity" `
            -Code "AUTH-$label-REFRESH-TENANT" `
            -Condition ($claims.tenant_id -eq $context.TenantId -and
                $claims.sub -eq (Get-JwtClaims $context.Token).sub -and
                $claims.role -eq "TENANT_OWNER") `
            -Description "Refresh preservou tenant, usuario e role."

        $csrf = Get-CsrfHeaders $context.Session

        $null = Test-Api `
            -Module "identity" `
            -Code "AUTH-$label-LOGOUT" `
            -Method "POST" `
            -Path "/api/v1/auth/logout" `
            -Headers $csrf `
            -Session $context.Session `
            -Expected @(204)

        $csrf = Get-CsrfHeaders $context.Session

        $null = Test-Api `
            -Module "identity" `
            -Code "AUTH-$label-REFRESH-AFTER-LOGOUT" `
            -Method "POST" `
            -Path "/api/v1/auth/refresh" `
            -Headers $csrf `
            -Session $context.Session `
            -Expected @(401)

        $null = $refreshCookies.Remove($context.Session)
    }

} catch {

    $fatalError = $_.Exception.Message

    Write-Host ""
    Write-Host "[ERRO] $fatalError" -ForegroundColor Red

} finally {

    $watch.Stop()
    $refreshCookies.Clear()
    $contexts.Clear()

    New-Item `
        -ItemType Directory `
        -Path $reportDirectory `
        -Force |
        Out-Null

    $allResults = @($results.ToArray())

    $passed = @(
        $allResults | Where-Object Approved
    ).Count

    $failed = @(
        $allResults | Where-Object { -not $_.Approved }
    ).Count

    $moduleResults = @(
        $allResults |
            Group-Object Module |
            ForEach-Object {

                [PSCustomObject]@{
                    Module = $_.Name
                    Total  = $_.Count
                    Passed = @(
                        $_.Group | Where-Object Approved
                    ).Count
                    Failed = @(
                        $_.Group |
                            Where-Object { -not $_.Approved }
                    ).Count
                }
            }
    )

    $approved = (
        $null -eq $fatalError -and
        $allResults.Count -gt 0 -and
        $failed -eq 0
    )

    $summary = [PSCustomObject]@{
        Project          = "SpaFlow API"
        RunId            = $runId
        StartedAt        = $startedAt.ToString("o")
        FinishedAt       = (Get-Date).ToString("o")
        DurationSeconds  = [math]::Round(
            $watch.Elapsed.TotalSeconds,
            2
        )
        Total            = $allResults.Count
        Passed           = $passed
        Failed           = $failed
        SuccessRate      = if ($allResults.Count -gt 0) {
            [math]::Round(
                ($passed / $allResults.Count) * 100,
                2
            )
        } else {
            0
        }
        ExecutionComplete = ($null -eq $fatalError)
        Approved          = $approved
        FatalError        = $fatalError
        ReportDirectory   = $reportDirectory
    }

    $allResults |
        Export-Csv `
            -Path (Join-Path $reportDirectory "tests.csv") `
            -Encoding UTF8

    $moduleResults |
        Export-Csv `
            -Path (Join-Path $reportDirectory "modules.csv") `
            -Encoding UTF8

    $summary |
        ConvertTo-Json -Depth 10 |
        Set-Content `
            -Path (Join-Path $reportDirectory "summary.json") `
            -Encoding UTF8

    $allResults |
        Where-Object { -not $_.Approved } |
        Export-Csv `
            -Path (Join-Path $reportDirectory "failures.csv") `
            -Encoding UTF8

    $createdBookings.ToArray() |
        ConvertTo-Json -Depth 10 |
        Set-Content `
            -Path (Join-Path $reportDirectory "bookings.json") `
            -Encoding UTF8

    $fixtures |
        ConvertTo-Json -Depth 10 |
        Set-Content `
            -Path (Join-Path $reportDirectory "fixtures.json") `
            -Encoding UTF8

    Write-Section "RESULTADOS POR MODULO"

    $moduleResults | Format-Table -AutoSize

    Write-Section "RESULTADO FINAL"

    $summary | Format-List

    if ($approved) {

        Write-Host `
            "[OK] Colecao HTTP aprovada." `
            -ForegroundColor Green

    } else {

        Write-Host `
            "[FAIL] Colecao HTTP nao aprovada." `
            -ForegroundColor Red
    }
}

if ($approved) {

    exit 0
}

exit 1