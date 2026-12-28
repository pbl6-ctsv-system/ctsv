import com.fasterxml.jackson.databind.ObjectMapper;

public final class AccountProbeTest {
    public static void main(String[] args) throws Exception {
        var m = new ObjectMapper();
        var link = m.createObjectNode().put("profileType", "student").put("profileId", "99")
                .put("code", "D4SV01").put("identityLinked", true).put("authVerified", true).put("sourcePresent", true);
        AccountProbe.verifyLink(link, "student", "99", "D4SV01");
        for (var field : new String[]{"profileType","profileId","code","identityLinked","authVerified","sourcePresent"}) {
            var copy = link.deepCopy();
            copy.remove(field);
            try {
                AccountProbe.verifyLink(copy, "student", "99", "D4SV01");
                throw new AssertionError("accepted missing " + field);
            } catch (IllegalStateException expected) {}
        }
        System.out.println("D4 account binding cases 7 OK");
    }
}
