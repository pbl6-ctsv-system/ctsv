package pbl6.ctsv.shared.ca;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import static java.nio.file.StandardOpenOption.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.Receipt;

/** Small durable receipt journal for the gap between CA success and the local SQL commit. No secrets/PDF bytes. */
public final class CaSigningCheckpoint {
    public record Entry(UUID operation,String inputHash,Receipt receipt) {}
    private final Path root;
    private final ObjectMapper json;
    public CaSigningCheckpoint(Path root,ObjectMapper json) {
        this.json=json;
        try { Files.createDirectories(root);if(Files.isSymbolicLink(root))throw new IOException();this.root=root.toRealPath(); }
        catch(IOException e){throw new CaFailure("CA_CHECKPOINT_UNAVAILABLE");}
    }
    private Path path(UUID operation) {
        var p=root.resolve(operation+".json").normalize();if(!p.getParent().equals(root)||Files.isSymbolicLink(p))throw new CaFailure("CA_CHECKPOINT_UNAVAILABLE");return p;
    }
    public synchronized Optional<Receipt> read(UUID operation,String hash) {
        var p=path(operation);if(!Files.exists(p,LinkOption.NOFOLLOW_LINKS))return Optional.empty();
        try {
            if(Files.size(p)>16384)throw new IOException();var e=json.readValue(Files.readAllBytes(p),Entry.class);
            if(!e.operation().equals(operation)||!e.inputHash().equals(hash)||!hash.equals(e.receipt().documentHash()))throw new IOException();return Optional.of(e.receipt());
        }catch(IOException|NullPointerException e){throw new CaFailure("CA_CHECKPOINT_INVALID");}
    }
    public synchronized void save(UUID operation,String hash,Receipt receipt) {
        if(!hash.equals(receipt.documentHash()))throw new CaFailure("CA_RECEIPT_MISMATCH");
        var old=read(operation,hash);if(old.isPresent()){if(!old.get().equals(receipt))throw new CaFailure("CA_CHECKPOINT_CONFLICT");return;}
        var temporary=root.resolve(UUID.randomUUID()+".tmp");
        try {
            byte[] data=json.writeValueAsBytes(new Entry(operation,hash,receipt));
            try(var channel=FileChannel.open(temporary,CREATE_NEW,WRITE)){var b=ByteBuffer.wrap(data);while(b.hasRemaining())channel.write(b);channel.force(true);}
            Files.move(temporary,path(operation),StandardCopyOption.ATOMIC_MOVE);
        }catch(IOException e){throw new CaFailure("CA_CHECKPOINT_UNAVAILABLE");}
        finally {try{Files.deleteIfExists(temporary);}catch(IOException ignored){}}
    }
    public synchronized void completed(UUID operation) {
        try{Files.deleteIfExists(path(operation));}catch(IOException e){throw new CaFailure("CA_CHECKPOINT_UNAVAILABLE");}
    }
}
