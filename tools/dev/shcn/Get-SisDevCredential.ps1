#requires -Version 7.0
[CmdletBinding()]
param([Parameter(Mandatory)][ValidatePattern('^[A-Za-z0-9_.-]{1,128}$')][string]$Username,[switch]$Reveal)
# Read a newly provisioned account's INITIAL password from the current Windows user's DPAPI vault.
# Not a password reset; never loads or reveals a password for an unrelated existing account.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
try{
 Open-ShcnTarget
 $account=Get-ShcnAccount $Username
 $protected=Get-ShcnEncryptedPassword $Username
 if($Username.StartsWith('dev.')){throw 'Only newly provisioned SIS account credentials are exposed by this command.'}
 if(-not $Reveal){
  [pscustomobject]@{Username=$Username;AccountId=$account.account_id;PasswordStorage='Windows DPAPI';InitialPassword='Use -Reveal to display on this machine.'}
  return
 }
 $password=Open-DevSecret $protected
 try{[pscustomobject]@{Username=$Username;InitialPassword=$password;Note='Initial credential only; a later user/admin password change is preserved.'}|Format-List}finally{$password=$null}
}finally{Close-ShcnTask}
