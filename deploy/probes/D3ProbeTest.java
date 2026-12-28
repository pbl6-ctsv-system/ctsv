/** Offline checks of the assertions used against D2 fixtures. No network or credentials. */
public class D3ProbeTest {
    public static void main(String[] args) {
        String auth = "{\"platformPermissions\":[\"ctsv.sync.manage\"]}";
        D3Probe.checkPermissions(auth);
        reject(() -> D3Probe.checkPermissions(auth.replace("platformPermissions", "other")));
        reject(() -> D3Probe.checkPermissions(auth.replace(".manage", ".manage.more")));
        String cookie = "ctsv_refresh=mock; Path=/api/xac-thuc; HttpOnly; Secure; SameSite=Strict";
        D3Probe.checkCookie(cookie);
        for (String attr : new String[]{"HttpOnly", "Secure", "SameSite=Strict", "Path=/api/xac-thuc"}) {
            reject(() -> D3Probe.checkCookie(cookie.replace(attr, "")));
        }
        String page = """
            {"mode":"full","source_epoch":"abc","items":[{"code":"D2-SIMULATED-001"}],"next_cursor":null}
            """;
        D3Probe.checkPage(page, "abc");
        reject(() -> D3Probe.checkPage(page, "xyz"));
        reject(() -> D3Probe.checkPage(page.replace("001","002"), "abc"));
        reject(() -> D3Probe.checkPage(page.replace("null","\"next\""), "abc"));
        String claims = """
            {"iss":"https://demo.invalid","aud":"ctsv","sub":"example"}
            """;
        D3Probe.checkClaims(claims, "https://demo.invalid", "example");
        reject(() -> D3Probe.checkClaims(claims, "https://other.invalid", "example"));
        reject(() -> D3Probe.checkClaims(claims, "https://demo.invalid", "other"));
        reject(() -> D3Probe.checkClaims(claims.replace("ctsv","other"), "https://demo.invalid", "example"));
        System.out.println("D3 offline: 4 valid + 12 rejected");
    }

    private static void reject(Runnable check) {
        try {
            check.run();
        } catch (AssertionError expected) {
            return;
        }
        throw new AssertionError("Probe accepted invalid response");
    }
}
