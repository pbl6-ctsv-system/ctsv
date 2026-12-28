param([Parameter(Mandatory)][string]$Directory)
$ErrorActionPreference = 'Stop'
if ($Directory -notmatch '^[A-Za-z]:[\\/]') { throw 'Local drive required.' }
for ($dir = [IO.DirectoryInfo]::new($Directory); $dir; $dir = $dir.Parent) {
    if ((Test-Path -LiteralPath (Join-Path $dir.FullName '.git')) -or
        ($dir.Exists -and ($dir.Attributes -band [IO.FileAttributes]::ReparsePoint))) {
        throw 'Keep D2 backups and credentials outside Git and linked directories.'
    }
}
