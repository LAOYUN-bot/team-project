param(
  [Parameter(Mandatory=$true)][string]$Json,
  [Parameter(Mandatory=$true)][string]$OutDir,
  [int]$Rate = -1
)
$ErrorActionPreference = "Stop"
$scenes = Get-Content -Raw -Encoding UTF8 $Json | ConvertFrom-Json
$voice = New-Object -ComObject SAPI.SpVoice
$tokens = $voice.GetVoices()
$idx = -1
$desc = ""
for ($i = 0; $i -lt $tokens.Count; $i++) {
  $d = $tokens.Item($i).GetDescription()
  if ($d -match "Huihui|Chinese|Zh") { $idx = $i; $desc = $d; break }
}
if ($idx -lt 0) { throw "no chinese SAPI voice" }
$voice.Voice = $tokens.Item($idx)
$voice.Rate = $Rate
$voice.Volume = 100
$result = @()
foreach ($s in $scenes) {
  $wav = Join-Path $OutDir ("{0}.wav" -f $s.id)
  if (Test-Path -LiteralPath $wav) { Remove-Item -LiteralPath $wav -Force }
  $stream = New-Object -ComObject SAPI.SpFileStream
  $stream.Open($wav, 3, $false)
  $voice.AudioOutputStream = $stream
  $voice.Speak($s.text) | Out-Null
  $stream.Close()
  $len = (Get-Item -LiteralPath $wav).Length
  $fs = [System.IO.File]::OpenRead($wav)
  $br = New-Object System.IO.BinaryReader($fs)
  $fs.Position = 22
  $channels = $br.ReadInt16()
  $rateHz = $br.ReadInt32()
  $fs.Position = 34
  $bits = $br.ReadInt16()
  $fs.Position = 40
  $dataLen = $br.ReadInt32()
  $br.Close(); $fs.Close()
  $seconds = [math]::Round($dataLen / ($channels * ($bits / 8) * $rateHz), 2)
  $result += [pscustomobject]@{ id = $s.id; seconds = $seconds; bytes = $len }
}
$result | Format-Table -AutoSize | Out-String | Write-Output
"VOICE=" + $desc
"TOTAL_SECONDS=" + [math]::Round((($result | Measure-Object -Property seconds -Sum).Sum), 2)
