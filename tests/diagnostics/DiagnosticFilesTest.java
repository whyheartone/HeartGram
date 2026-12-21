package org.telegram.messenger;

import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;

public final class DiagnosticFilesTest {
    static int checks;
    static void ok(boolean b) { if (!b) throw new AssertionError("case " + (checks+1)); checks++; }
    static DiagnosticFiles.Open append = file -> Files.newOutputStream(file.toPath(),
        StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
    static void sized(Path p, int n) throws Exception {
        try (RandomAccessFile file = new RandomAccessFile(p.toFile(),"rw")) { file.setLength(n); }
    }
    static void expectIO(Action a) throws Exception {
        try { a.run(); throw new AssertionError("missing refusal"); } catch (IOException expected) { checks++; }
    }
    interface Action { void run() throws Exception; }
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory(Paths.get(args[0]).toAbsolutePath(), "java-");
        Path cur = dir.resolve("session-main.txt"), prev = dir.resolve("session-main.txt.previous");
        byte[] row = new byte[32]; Arrays.fill(row,(byte)'x');
        for (String role : new String[]{"main","widgets","nagramx"}) {
            ok(role.equals(DiagnosticFiles.role(role.equals("main")?"app":"app:"+role, "app")));
            ok(DiagnosticFiles.managed("session-"+role+"_net.txt.previous"));
        }
        ok(DiagnosticFiles.role(null,"app") == null && DiagnosticFiles.role("app:other","app") == null);
        try(DiagnosticFiles.Ring ring = new DiagnosticFiles.Ring(cur.toFile(),64,append)) {
            for(int i=0;i<4096;i++) { row[0]=(byte)(i%127); ring.write(row); }
            ok(Files.size(cur)==64 && Files.size(prev)==64);
            ok(Files.readAllBytes(cur)[32]==(byte)(4095%127));
            ok(Files.readAllBytes(prev)[32]==(byte)(4093%127));
            try(InputStream export = Files.newInputStream(cur)) {
                ring.write(row);
                ok(export.read()==(byte)(4094%127)); // open export fd still refers to old segment
            }
        }
        try(DiagnosticFiles.Ring restarted = new DiagnosticFiles.Ring(cur.toFile(),64,append)) {
            restarted.write("latest".getBytes(StandardCharsets.UTF_8));
            ok(Files.size(cur)==38);
            restarted.write(new byte[300]); // a single oversized write is still bounded
            ok(Files.size(cur)<=64 && Files.size(prev)<=64);
        }
        Path foreign=dir.resolve("session-widgets_net.txt"); sized(foreign,11);
        Path userZip=dir.resolve("logs (3).zip"); sized(userZip,23);
        Path arbitrary=dir.resolve("unrelated.txt"); sized(arbitrary,5);
        Path recent=dir.resolve("2030_12_21-17_11_00.txt"); sized(recent,3*DiagnosticFiles.MIB);
        Path over=dir.resolve("2030_12_21-17_09_00_net.txt"); sized(over,7*DiagnosticFiles.MIB);
        Path expired=dir.resolve("2030_12_14-17_09_00_mtproto.txt"); sized(expired,64);
        long now=System.currentTimeMillis();
        ok(expired.toFile().setLastModified(now-DiagnosticFiles.AGE-1000));
        ok(over.toFile().setLastModified(now-1000));
        Path outside=Files.createTempFile(dir.getParent(),"outside-", ".txt"); sized(outside,31);
        Path bad=dir.resolve("2030_12_21-17_08_00.txt"); Files.createSymbolicLink(bad,outside);
        DiagnosticFiles.pruneLegacy(dir.toFile(),now,false);
        ok(Files.exists(recent) && !Files.exists(over) && !Files.exists(expired));
        ok(Files.exists(cur) && Files.exists(prev) && Files.size(foreign)==11);
        ok(Files.size(userZip)==23 && Files.size(arbitrary)==5 && Files.size(outside)==31);
        ok(Files.isSymbolicLink(bad));
        expectIO(()->new DiagnosticFiles.Ring(bad.toFile(),64,append));
        Path linkedDir=dir.resolve("alias"); Files.createSymbolicLink(linkedDir,dir);
        expectIO(()->new DiagnosticFiles.Ring(linkedDir.resolve("inner.txt").toFile(),64,append));
        Path linkedPrev=dir.resolve("blocked.txt.previous"); Files.createSymbolicLink(linkedPrev,outside);
        try(DiagnosticFiles.Ring blocked=new DiagnosticFiles.Ring(dir.resolve("blocked.txt").toFile(),8,append)) {
            blocked.write(new byte[8]);
            expectIO(()->blocked.write(1));
            for (int i=0;i<1000;i++) blocked.write(i); // suppressed rather than 1000 logcat errors
            ok(Files.size(dir.resolve("blocked.txt"))==8 && Files.size(outside)==31);
        }
        DiagnosticFiles.Repeats repeats=new DiagnosticFiles.Repeats();
        ok(repeats.take("Example.first",1000)==0);
        for(int i=0;i<5283;i++) if(repeats.take("Example.first",1001+i)!=-1) throw new AssertionError();
        ok(repeats.take("Other.different",7000)==0 && repeats.take("Example.first",31000)==5283);
        ok(repeats.take("Example.first",31001)==-1 && repeats.take("Example.first",5)==1);
        for(int i=0;i<65;i++) ok(repeats.take("distinct"+i,2000)==0);
        File zip=dir.resolve("logs.zip").toFile(), snap=dir.resolve("session-logcat-123.log").toFile();
        sized(zip.toPath(), 20); sized(snap.toPath(), 24);
        File oldSnapshot=dir.resolve("HeartGram-1900000000000.log").toFile();
        sized(oldSnapshot.toPath(),18);
        ok(DiagnosticFiles.includeInExport(cur.toFile(),zip,snap,true,"HeartGram"));
        ok(DiagnosticFiles.includeInExport(prev.toFile(),zip,snap,true,"HeartGram"));
        ok(DiagnosticFiles.includeInExport(snap,zip,snap,true,"HeartGram"));
        ok(!DiagnosticFiles.includeInExport(snap,zip,snap,false,"HeartGram"));
        ok(!DiagnosticFiles.includeInExport(oldSnapshot,zip,snap,true,"HeartGram"));
        ok(!DiagnosticFiles.includeInExport(zip,zip,snap,true,"HeartGram"));
        ok(!DiagnosticFiles.includeInExport(userZip.toFile(),zip,snap,true,"HeartGram"));
        ok(!DiagnosticFiles.includeInExport(bad.toFile(),zip,snap,true,"HeartGram"));
        DiagnosticFiles.pruneLegacy(dir.toFile(), now, true);
        ok(!Files.exists(recent)&&Files.exists(cur)&&Files.exists(foreign)&&Files.exists(userZip));
        System.out.println("Java " + checks + " assertions, 4096 rotations workload writes, 5283 duplicate errors suppressed");
    }
}
