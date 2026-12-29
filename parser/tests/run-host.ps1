param(
    [string]$JavaBin = "",
    [Parameter(Mandatory=$true)][string]$JsonJar,
    [string]$LiveBundle = "",
    [string]$StagingBundle = "",
    [string]$ReviewSource = "",
    [string]$ReviewExpected = "",
    [string]$ReviewDirectory = ""
)

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$dependencies = (Resolve-Path -LiteralPath $JsonJar).Path
if ($LiveBundle) { $LiveBundle = (Resolve-Path -LiteralPath $LiveBundle).Path }
if ($StagingBundle) { $StagingBundle = (Resolve-Path -LiteralPath $StagingBundle).Path }
$java = if ($JavaBin) { Join-Path $JavaBin 'java.exe' } else { 'java' }
$javac = if ($JavaBin) { Join-Path $JavaBin 'javac.exe' } else { 'javac' }
if ([bool]$ReviewSource -ne [bool]$ReviewExpected) { throw 'Specify -ReviewSource and -ReviewExpected together.' }
if ($ReviewSource) {
    $ReviewSource = (Resolve-Path -LiteralPath $ReviewSource).Path
    $ReviewExpected = (Resolve-Path -LiteralPath $ReviewExpected).Path
}
$output = Join-Path $repo 'build/host-pickup-fixtures'
New-Item -Path $output -ItemType Directory -Force | Out-Null
$cp = "$output$([IO.Path]::PathSeparator)$dependencies"
$source = Join-Path $repo 'app/src/main/java/org/delivery/overlaytest'
$classes = @('FontBlockDns','PickupText','PickupRules','PickupRulePatterns','PickupRuleManifest','BatchPickupParser',
    'PickupBatchCommon','PickupRecipientList','PickupImportText','PickupBatch','PickupBatchItem',
    'PickupBatchResult','PickupAddress','PickupRegions','PickupFare','PickupBatchRunState','PickupRuleSignature','PickupCargoDraft','PickupPartyEdit',
    'PickupDeliveryTable','PickupPhotoImport','DeliveryProgress','DeliveryProgressReader','DeliveryProgressText','DeliveryProgressPlacement','DeliveryProgressDashboard','DeliveryZoneSweep','DeliveryCardDiagnostic','CardRowCheck','DeliveryCardRow','DeliverySwipeProbe','DeliveryWindowReadAudit','DeliveryManualZoneScan','PickupCompletionText','PickupTally','CodLedger','QuickMove','PhoneMemo')
$production = $classes | ForEach-Object { Join-Path $source "$_.java" }
$production += @('Address','AddressAliases','BusinessName','OcrAddress','SelectedAddresses','PostalAddressDisplay') |
    ForEach-Object { Join-Path $source "$_.java" }
$tests = @(Get-ChildItem -LiteralPath $PSScriptRoot -Filter '*Fixtures.java' -File | ForEach-Object FullName)
$tests += Join-Path $PSScriptRoot 'PickupReviewReplay.java'
& $javac -encoding UTF-8 -cp $cp -d $output @production @tests
if ($LASTEXITCODE) { exit $LASTEXITCODE }

$failures = New-Object 'System.Collections.Generic.List[string]'
function Check-Fixtures([string]$Name, [string[]]$Arguments = @()) {
    & $java '-Dfile.encoding=UTF-8' -cp $cp "org.delivery.overlaytest.$Name" @Arguments
    if ($LASTEXITCODE) { $failures.Add("$Name $Arguments"); }
}

function Check-Review([string]$Rules) {
    if ($ReviewSource) { Check-Fixtures 'PickupReviewReplay' @($Rules, $ReviewSource, $ReviewExpected) }
    if (!$ReviewDirectory) { return }
    $cases = @(Get-ChildItem -LiteralPath $ReviewDirectory -File -Filter '*.txt' | Sort-Object Name)
    if (!$cases.Count) { throw 'Review directory contains no inputs.' }
    foreach ($case in $cases) {
        $expected = Join-Path $case.DirectoryName ($case.BaseName + '.expected.json')
        if (!(Test-Path -LiteralPath $expected -PathType Leaf)) { throw "Missing independent golden for $($case.Name)" }
        Check-Fixtures 'PickupReviewReplay' @($Rules, $case.FullName, $expected)
    }
}

$bundled = Join-Path $repo 'parser'
Write-Output '[Bundled rules]'
Check-Fixtures 'ParserFixtures' @($bundled, '1.3.0')
Check-Fixtures 'BatchPickupFixtures' @($bundled)
Check-Fixtures 'PickupIntegratedFixtures' @($bundled)
Check-Fixtures 'PickupFollowupFixtures' @($bundled)
Check-Fixtures 'PickupThirdFixtures' @($bundled)
Check-Fixtures 'PickupCargoDraftFixtures'
Check-Fixtures 'PickupPartyEditFixtures'
Check-Fixtures 'PickupUnifiedFixtures' @($bundled)
Check-Fixtures 'BatchPickupRunFixtures'
Check-Fixtures 'DeliveryProgressFixtures'
Check-Fixtures 'DeliveryProgressDashboardFixtures'
Check-Fixtures 'PostalAddressDisplayFixtures'
Check-Fixtures 'PickupCompletionFixtures'
Check-Fixtures 'PickupTallyFixtures'
Check-Fixtures 'CodLedgerFixtures'
Check-Fixtures 'FontBlockDnsFixtures'
Check-Fixtures 'QuickMoveFixtures'
Check-Fixtures 'PhoneMemoFixtures'
Check-Review $bundled
foreach ($channel in @(@($LiveBundle, 'parser-live'), @($StagingBundle, 'parser-staging'))) {
    if (!$channel[0]) { continue }
    Write-Output "[$($channel[1]) signed bundle]"
    Check-Fixtures 'RuleSignatureFixtures' @($channel[0], '1.3.0', $channel[1])
    Check-Fixtures 'BatchPickupFixtures' @($channel[0])
    Check-Fixtures 'PickupIntegratedFixtures' @($channel[0])
    Check-Fixtures 'PickupFollowupFixtures' @($channel[0])
    Check-Fixtures 'PickupThirdFixtures' @($channel[0])
    Check-Fixtures 'PickupUnifiedFixtures' @($channel[0])
    Check-Review $channel[0]
}
if ($failures.Count) {
    Write-Output ('Failed suites: ' + ($failures -join '; '))
    exit 1
}
