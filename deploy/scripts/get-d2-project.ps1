param(
    [Parameter(Mandatory)][ValidateSet('integration','standalone')][string]$Mode,
    [Parameter(Mandatory)][string]$Root,
    [string]$S3Scale,
    [switch]$Restored
)
if ($S3Scale) {
    if ($Mode -ne 'integration' -or $Restored -or $S3Scale -notin 'small','large' -or
        $Root -cne "D:/PBL6-Deployment/s3/$S3Scale") { throw 'Wrong S3 target' }
    return "ctsv-d2-s3$S3Scale"
}
if ([IO.Path]::GetFullPath($Root).Replace('\','/') -match '^D:/PBL6-Deployment/s3(/|$)') {
    throw 'Missing S3 scale'
}
if ($Restored) {
    if ($Mode -eq 'integration') { return 'ctsv-d2-d7pair' }
    return 'ctsv-d2-d7solo'
}
return "ctsv-d2-$Mode"
