# Installs CAT on Windows for one harness, Claude Code or Codex: the release's plugin, with its Java runtime and
# installer, and the agent permissions that later updates need, by running the install of the installer in the plugin
# that this release publishes for the harness. Each release publishes one such script for each harness, named
# claude-installer.ps1 and codex-installer.ps1.
#
# Run the release's script in Windows PowerShell 5.1 or later:
#   irm https://github.com/holdmyspot-com/cat/releases/download/<tag>/codex-installer.ps1 | iex
# The script takes no argument and no version: its harness, its release tag and every archive digest are fixed when the
# release is published. It refuses an argument by naming it, before it downloads anything. It downloads only its
# harness's plugin archive, checks its SHA-256 digest before extracting anything, extracts it into a temporary folder,
# runs the plugin's installer from there and deletes the folder. The installer's output is the script's output, and
# $LASTEXITCODE holds its exit status; a nonzero status also throws. The installer asks the harness to install the
# plugin. To uninstall CAT, ask the agent to uninstall it: the agent gives you the installed plugin's installer
# uninstall command, which you run in a terminal after ending every session of
# the harness.
#
# Everything below runs in a script block of its own, because Invoke-Expression runs the text in the caller's session,
# which must not keep the strict mode, the error preference or the functions that the script sets.
& {
	Set-StrictMode -Version 2.0
	$ErrorActionPreference = 'Stop'
	$ProgressPreference = 'SilentlyContinue'

	# The generator replaces these three values when it publishes the script with a release. A here-string keeps its lines
	# as they are, so the digests start at the beginning of each line.
	$CatHarness = '@CAT_HARNESS@'
	$CatReleaseTag = '@CAT_RELEASE_TAG@'
	if ($args.Count -gt 0)
	{
		throw "Unsupported argument: $($args[0]).`n" +
			"Usage: $CatHarness-installer.ps1. This script installs only CAT $CatReleaseTag and takes no argument. " +
			"To install another release, run that release's own $CatHarness-installer.ps1."
	}

	$CatSha256Sums = @'
@CAT_SHA256SUMS@
'@
	$CatDownloadUrl = "https://github.com/holdmyspot-com/cat/releases/download/$CatReleaseTag"

	# Downloads one named release asset into WorkDirectory and returns its path only after its embedded SHA-256 matches.
	# Throws when the asset has no unique digest, the download fails, or its bytes differ from the published digest.
	function Get-CatVerifiedAsset([string] $Name, [string] $WorkDirectory)
	{
		$entries = @($CatSha256Sums -split '\r?\n' | Where-Object { ($_ -split '  ', 2)[-1] -ceq $Name })
		if ($entries.Count -ne 1) { throw "CAT $CatReleaseTag publishes no asset named $Name." }
		$expected = ($entries[0] -split '  ', 2)[0]
		$archive = Join-Path $WorkDirectory $Name
		Invoke-WebRequest -Uri "$CatDownloadUrl/$Name" -OutFile $archive -UseBasicParsing
		$actual = (Get-FileHash -Algorithm SHA256 -LiteralPath $archive).Hash
		if ($actual -ne $expected)
		{
			Remove-Item -LiteralPath $archive -Force
			throw "The download of $Name does not match the SHA-256 digest that CAT $CatReleaseTag published, so CAT " +
				"changed nothing. Expected $expected, received $actual."
		}
		return $archive
	}

	# Extracts a verified Archive into a fresh Directory and returns its single top directory, which must be Name.
	# Throws when tar fails or the archive's top directory differs, without running extracted code.
	function Expand-CatVerifiedAsset([string] $Archive, [string] $Directory, [string] $Name)
	{
		New-Item -ItemType Directory -Path $Directory | Out-Null
		$tar = Join-Path $env:SystemRoot 'System32\tar.exe'
		& $tar -xzf $Archive -C $Directory | Out-Host
		if ($LASTEXITCODE -ne 0) { throw "tar could not extract $Archive; it exited with status $LASTEXITCODE." }
		$entries = @(Get-ChildItem -LiteralPath $Directory -Force)
		$isOneRealDirectory = ($entries.Count -eq 1) -and ($entries[0].Name -ceq $Name) -and $entries[0].PSIsContainer -and
			(($entries[0].Attributes -band [IO.FileAttributes]::ReparsePoint) -eq 0)
		if (-not $isOneRealDirectory)
		{
			throw "The archive $(Split-Path -Leaf $Archive) does not hold exactly the directory $Name."
		}
		return $entries[0].FullName
	}

	# PROCESSOR_ARCHITEW6432 names the machine's processor when this process runs under WOW64 or under emulation, such as
	# an x64 PowerShell on Windows ARM64, and PROCESSOR_ARCHITECTURE names the process's own processor otherwise. A
	# Windows ARM64 machine gets the native plugin, whichever process runs this script.
	$architecture = $env:PROCESSOR_ARCHITEW6432
	if (-not $architecture) { $architecture = $env:PROCESSOR_ARCHITECTURE }
	switch ($architecture)
	{
		'AMD64' { $CatPlatform = 'windows-x64' }
		'ARM64' { $CatPlatform = 'windows-arm64' }
		default { throw "Unsupported platform: Windows $architecture." }
	}
	if (-not $env:TEMP) { throw 'TEMP must name a directory for the downloaded plugin.' }

	# Each harness moves its home with its own variable
	if ($CatHarness -eq 'claude')
	{
		$harnessHome = $env:CLAUDE_CONFIG_DIR
		$defaultHome = '.claude'
	}
	else
	{
		$harnessHome = $env:CODEX_HOME
		$defaultHome = '.codex'
	}
	if (-not $harnessHome) { $harnessHome = Join-Path ([Environment]::GetFolderPath('UserProfile')) $defaultHome }
	$harnessHome = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($harnessHome)
	# GitHub requires TLS 1.2, which Windows PowerShell 5.1 enables only when explicitly requested.
	[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor `
		[Net.SecurityProtocolType]::Tls12
	$work = Join-Path $env:TEMP ('cat-' + [Guid]::NewGuid().ToString('N'))
	New-Item -ItemType Directory -Path $work | Out-Null
	try
	{
		$name = "cat-$CatHarness-$CatPlatform-$CatReleaseTag"
		$archive = Get-CatVerifiedAsset "$name.tar.gz" $work
		$plugin = Expand-CatVerifiedAsset $archive (Join-Path $work 'extracted') $name
		# The plugin's launcher runs the Java runtime in the plugin's own bin folder
		$launcher = Join-Path $plugin 'bin\installer.ps1'
		if (-not (Test-Path -LiteralPath $launcher -PathType Leaf))
		{
			throw "CAT's $CatHarness plugin $CatReleaseTag has no installer for $CatPlatform at $launcher."
		}
		$powershell = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
		# Windows PowerShell treats native standard error as errors when it is redirected, so let it pass and keep the
		# exit status
		$ErrorActionPreference = 'Continue'
		& $powershell -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $launcher --home $harnessHome `
			install --harness $CatHarness
		$status = $LASTEXITCODE
		$ErrorActionPreference = 'Stop'
		if ($status -ne 0) { throw "CAT's installer install exited with status $status." }
	}
	finally
	{
		Remove-Item -LiteralPath $work -Recurse -Force
	}
} @args
