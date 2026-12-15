$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if (Test-Path -LiteralPath '.env' -PathType Leaf) {
        $allowed = '^(OPENROUTER_[A-Z_]+|DEEPSEEK_API_KEY|AI_[A-Z0-9_]+|ATTEMPTS_[A-Z0-9_]+|POSTGRES_[A-Z_]+|APP_ADMIN_[A-Z_]+|SPRING_PROFILES_ACTIVE)$'
        foreach ($line in [IO.File]::ReadAllLines((Join-Path $PSScriptRoot '.env'))) {
            if ($line -notmatch '^\s*([A-Z_][A-Z_0-9]*)\s*=\s*(.*?)\s*$') { continue }
            $name = $Matches[1]
            $value = $Matches[2]
            if ($name -notmatch $allowed -or [Environment]::GetEnvironmentVariable($name, 'Process')) { continue }
            if ($value.Length -ge 2 -and ($value[0] -eq '"' -or $value[0] -eq "'") -and $value[-1] -eq $value[0]) {
                $value = $value.Substring(1, $value.Length - 2)
            }
            [Environment]::SetEnvironmentVariable($name, $value, 'Process')
        }
    }
    & .\mvnw.cmd spring-boot:run @args
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
