package pbl6.ctsv.shcn.xemlich;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import javax.net.ssl.*;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Ephemeral fixture keys. Tokens and passwords stay in memory; PEM/TLS files use the OS temp directory. */
final class XemLichTestKeys {
 static final String ISSUER="https://127.0.0.1:8443";
 final KeyPair auth;final Path privateKey,publicKey,keyStore;final String password;final SSLContext tls;
 XemLichTestKeys(){try{
  var gen=KeyPairGenerator.getInstance("RSA");gen.initialize(2048);auth=gen.generateKeyPair();privateKey=pem("PRIVATE KEY",auth.getPrivate().getEncoded());publicKey=pem("PUBLIC KEY",auth.getPublic().getEncoded());
  Path dir=Files.createTempDirectory("shcn-lich01-tls-");dir.toFile().deleteOnExit();keyStore=dir.resolve("test.p12");keyStore.toFile().deleteOnExit();password=UUID.randomUUID().toString();
  var command=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","keytool.exe").toString(),"-genkeypair","-keyalg","RSA","-keysize","2048","-alias","lich01","-dname","CN=127.0.0.1","-ext","SAN=ip:127.0.0.1","-validity","2","-storetype","PKCS12","-keystore",keyStore.toString(),"-storepass:env","SHCN_TEST_TLS_PASSWORD","-noprompt");command.environment().put("SHCN_TEST_TLS_PASSWORD",password);
  var child=command.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();if(!child.waitFor(20,java.util.concurrent.TimeUnit.SECONDS)){child.destroyForcibly();throw new IllegalStateException("Test TLS timeout");}if(child.exitValue()!=0)throw new IllegalStateException("Test TLS generation failed");
  var store=KeyStore.getInstance("PKCS12");try(var in=Files.newInputStream(keyStore)){store.load(in,password.toCharArray());}var trust=KeyStore.getInstance("PKCS12");trust.load(null,null);trust.setCertificateEntry("lich01",store.getCertificate("lich01"));var tf=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tf.init(trust);tls=SSLContext.getInstance("TLS");tls.init(null,tf.getTrustManagers(),null);
 }catch(Exception e){throw new IllegalStateException("Cannot prepare LICH01 test keys",e);}}
 void properties(DynamicPropertyRegistry r){r.add("ctsv.auth.issuer",()->ISSUER);r.add("ctsv.auth.audience",()->"ctsv");r.add("ctsv.auth.signing-kid",()->"lich01-test");r.add("ctsv.auth.private-key",privateKey::toString);r.add("ctsv.auth.public-keys[lich01-test]",publicKey::toString);r.add("server.ssl.enabled",()->true);r.add("server.ssl.key-store",()->keyStore.toUri().toString());r.add("server.ssl.key-store-type",()->"PKCS12");r.add("server.ssl.key-store-password",()->password);}
 String token(UUID account,long version){try{var json=new ObjectMapper();var enc=Base64.getUrlEncoder().withoutPadding();long now=Instant.now().getEpochSecond();String h=enc.encodeToString(json.writeValueAsBytes(Map.of("alg","RS256","typ","JWT","kid","lich01-test"))),p=enc.encodeToString(json.writeValueAsBytes(Map.of("iss",ISSUER,"aud","ctsv","sub",account.toString(),"iat",now,"exp",now+900,"tokenVersion",Long.toString(version))));String input=h+"."+p;var sign=Signature.getInstance("SHA256withRSA");sign.initSign(auth.getPrivate());sign.update(input.getBytes(StandardCharsets.US_ASCII));return input+"."+enc.encodeToString(sign.sign());}catch(Exception e){throw new IllegalStateException(e);}}
 static Path pem(String label,byte[] bytes)throws Exception{Path p=Files.createTempFile("lich01-synthetic-",".pem");p.toFile().deleteOnExit();Files.writeString(p,"-----BEGIN "+label+"-----\n"+Base64.getEncoder().encodeToString(bytes)+"\n-----END "+label+"-----");return p;}
}
