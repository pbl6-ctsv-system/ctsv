# Pure configuration checks. Does not connect to a database or write a file.
function Get-SecretaryDevSettings([Collections.IDictionary]$Current,[string]$MappingPath){
 $pathValue=[IO.Path]::GetFullPath($MappingPath).Replace('\','/')
 $enabledKey='ctsv.shcn.secretary.dev.enabled';$fileKey='ctsv.shcn.secretary.dev.assignments-file'
 if($Current.Contains($enabledKey) -and $Current[$enabledKey] -cne $true){throw 'Simulation was explicitly disabled. No automatic re-enable.'}
 if($Current.Contains($fileKey) -and $Current[$fileKey] -cne $pathValue){throw 'Existing simulation points to a different mapping. No automatic replacement.'}
 $result=[ordered]@{};foreach($key in $Current.Keys){$result[$key]=$Current[$key]}
 $result[$enabledKey]=$true;$result[$fileKey]=$pathValue
 return $result
}
function Get-SecretaryDevProperties([string]$Current,[string]$MappingPath){
 $pathValue=[IO.Path]::GetFullPath($MappingPath).Replace('\','/')
 $result=$Current
 foreach($item in @(@{key='ctsv.shcn.secretary.dev.enabled';value='true'},@{key='ctsv.shcn.secretary.dev.assignments-file';value=$pathValue})){
  $pattern='(?m)^[ \t]*'+[regex]::Escape($item.key)+'[ \t]*[:=][ \t]*([^\r\n]*)(?=\r?$)'
  $matches=[regex]::Matches($result,$pattern)
  if($matches.Count -gt 1){throw 'Duplicate secretary configuration keys. No automatic replacement.'}
  if($matches.Count -eq 1){
   $value=$matches[0].Groups[1].Value.Trim()
   if($item.key.EndsWith('.enabled') -and $value -cne 'true'){throw 'Simulation was explicitly disabled. No automatic re-enable.'}
   if($item.key.EndsWith('.assignments-file') -and $value -cne $pathValue){throw 'Existing simulation points to a different mapping. No automatic replacement.'}
   $line=$item.key+'='+$item.value
   $result=[regex]::Replace($result,$pattern,[Text.RegularExpressions.MatchEvaluator]{param($match) $line})
  }else{$result=$result.TrimEnd()+[Environment]::NewLine+$item.key+'='+$item.value+[Environment]::NewLine}
 }
 return $result
}
function Assert-SecretaryDevMapping([Collections.IDictionary]$Existing,[Collections.IDictionary]$Planned,[datetimeoffset]$Now){
 if($Existing['package'] -cne $Planned['package'] -or $Existing['database'] -cne $Planned['database'] -or $Existing['sourceCode'] -cne $Planned['sourceCode'] -or @($Existing['assignments']).Count -ne @($Planned['assignments']).Count){throw 'Existing mapping differs. No automatic replacement.'}
 foreach($candidate in $Planned['assignments']){
  $matches=@($Existing['assignments']|Where-Object {$_['userId'] -ceq $candidate.userId -and $_['staffId'] -ceq $candidate.staffId -and $_['unitId'] -ceq $candidate.unitId})
  if($matches.Count -ne 1 -or $matches[0]['active'] -ne $true -or [datetimeoffset]$matches[0]['validUntil'] -le $Now -or [datetimeoffset]$matches[0]['validFrom'] -ge [datetimeoffset]$matches[0]['validUntil']){throw 'Existing mapping was changed, revoked or expired. No automatic regrant or renewal.'}
 }
}
