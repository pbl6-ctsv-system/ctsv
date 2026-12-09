package pbl6.ctsv.auth;

/** DEV-only bridge to the application's existing Argon2id password policy. Never prints plaintext. */
public final class ShcnLeaderPassword {
    public static void main(String[] args) {
        try {
            var credentials=new AuthCredentials();
            for(String key:new String[]{"SHCN_PP_PASSWORD","SHCN_PHT_PASSWORD"}){
                String password=System.getenv(key);
                if(password==null)throw new IllegalStateException();
                System.out.println(credentials.hash(password));
            }
        } catch(Exception e) {
            System.err.println("DEV password hashing failed; credential values were not logged.");
            System.exit(1);
        }
    }
}
