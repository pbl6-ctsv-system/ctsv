#requires -Version 7.4
param([switch]$WithCaStub)
# Run after mvn -o -Dtest=DrlDossierPdfRendererTest test. No host application classes or network.
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$target=(Resolve-Path "$PSScriptRoot/../../target").Path
$test='pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRendererTest'
$report=[xml](Get-Content "$target/surefire-reports/TEST-$test.xml" -Raw)
$classPath=($report.testsuite.properties.property | Where-Object name -eq 'java.class.path').value.Split(';',[StringSplitOptions]::RemoveEmptyEntries)
$libs=$classPath | Where-Object { (Split-Path $_ -Leaf) -match '^(assertj-core|apiguardian-api|opentest4j|junit-jupiter-(api|engine)|junit-platform-(engine|commons))-[\d.]+\.jar$' }
$engine=$libs | Where-Object { $_ -like '*junit-platform-engine-*.jar' }
$launcher=$engine.Replace('junit-platform-engine','junit-platform-launcher')
$dir=New-Item -ItemType Directory -Path "$target/d6-pdf-$([guid]::NewGuid())"
try {
    Copy-Item -LiteralPath ($libs + $launcher) -Destination $dir
    $pkg='pbl6/ctsv/drl/service/dossier/pdf'
    $dest=New-Item -ItemType Directory -Path "$dir/$pkg" -Force
    $tests=Get-ChildItem "$target/test-classes/$pkg/DrlDossierPdfRendererTest*.class"
    if (!$tests) { throw 'Compile the renderer test classes with Maven first' }
    $tests | Copy-Item -Destination $dest
    $suite=@($test)
    if ($WithCaStub) {
        $ca=New-Item -ItemType Directory -Path "$dir/pbl6/ctsv/ca" -Force
        Copy-Item "$target/test-classes/pbl6/ctsv/ca/*.class" $ca.FullName
        foreach ($name in 'CaDutClientTest','CaTokenLifecycleHttpTest','CaSigningSequenceTest','CaDutRecoveryTest') {
            $suite+="pbl6.ctsv.ca.$name"
        }
    }
    @'
import java.io.PrintWriter;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.core.*;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

public class PdfSuite {
    public static void main(String[] args) {
        var request = LauncherDiscoveryRequestBuilder.request();
        for (String name : args) request.selectors(DiscoverySelectors.selectClass(name));
        var suite = request.build();
        var listener = new SummaryGeneratingListener();
        LauncherFactory.create().execute(suite, listener);
        var summary = listener.getSummary();
        var out = new PrintWriter(System.out, true);
        summary.printFailuresTo(out);
        summary.printTo(out);
        if (summary.getTestsSucceededCount() < 11 + args.length - 1 || summary.getTestsSucceededCount() != summary.getTestsFoundCount()
                || summary.getTotalFailureCount() != 0) System.exit(1);
    }
}
'@ | Set-Content "$dir/PdfSuite.java" -Encoding utf8
    javac --release 21 -cp "$dir/*" -d $dir "$dir/PdfSuite.java"
    docker --context desktop-linux run --rm --pull never --network none --read-only --tmpfs /tmp `
        --mount "type=bind,source=$dir,target=/probe,readonly" --entrypoint java ctsv-d6/ctsv:local `
        '-Djava.awt.headless=true' '-Duser.home=/tmp' '-Dloader.path=/probe' '-Dloader.main=PdfSuite' `
        -cp /app/service.jar org.springframework.boot.loader.launch.PropertiesLauncher @suite
} finally {
    if ($dir.Parent.FullName -eq $target -and $dir.Name -match '^d6-pdf-[a-f0-9-]{36}$') {
        Remove-Item -LiteralPath $dir.FullName -Recurse -Force
    }
}
