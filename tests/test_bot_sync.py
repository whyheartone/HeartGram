"""Exercise production stage-queue sync logic with a controllable RPC and storage queue."""
from test_hg4_websupport import JAVA, run_java


MESSENGER = JAVA / "org/telegram/messenger"


def test_bot_sync_recovery(tmp_path):
    source = (MESSENGER / "MessagesController.java").read_text("utf-8")
    methods = source[source.index("public void restartBotDifference()"):source.index("private int getUpdateSeq(")]
    difference = source[source.index("public void getDifference()"):source.index("public void markDialogAsUnread(")]
    # Keep dispatch, retry, and cursor application. Stand in for dialogs and queued message writes.
    start = difference.index("AndroidUtilities.runOnUIThread(", difference.index("finishBotDifferenceTooLong(res.pts)"))
    end = difference.index("if (res instanceof TLGen_updates_Difference_difference) {", start)
    assert "if (!bot && res instanceof TLGen_updates_Difference_differenceSlice)" in difference[start:end]
    difference = difference[:start] + """
            throw new AssertionError("attempted to reset bot dialogs");
        } else {
            apply = () -> {
    """ + difference[end:]
    start = difference.index("if (BuildVars.LOGS_ENABLED)", difference.index("apply = () ->"))
    difference = difference[:start] + "}; }" + difference[difference.index(
        "} else {\n                gettingDifference = false;", start):]
    run_java(tmp_path, [], {"android.os.SystemClock": """public class SystemClock {
            public static long elapsedRealtime(){return 10;}
        }"""}, """
        import android.os.SystemClock;
        import java.util.*;
        class Sync {
            static class TLObject {}
            static class TLRPC {
                static class TL_error { int code=-1000; }
            }
            static class SimBindController {static boolean isFrozen(int account){return false;}}
            static class TLMethod<T> extends TLObject {}
            static class TLMethod_updates_getState extends TLMethod<TLObject> {}
            static class TLMethod_updates_getDifference extends TLMethod<TLObject> { int pts,date,qts,flags,pts_total_limit; }
            static class TLGen_updates_State extends TLObject { int pts=20,seq=2,date=3,qts=4; }
            static class TLGen_updates_Difference extends TLObject {
                int pts=90,seq=6,date=7;
                TLGen_updates_State intermediate_state=new TLGen_updates_State(),state=new TLGen_updates_State();
            }
            static class TLGen_updates_Difference_difference extends TLGen_updates_Difference {}
            static class TLGen_updates_Difference_differenceTooLong extends TLGen_updates_Difference {}
            static class TLGen_updates_Difference_differenceSlice extends TLGen_updates_Difference {}
            static class TLGen_updates_Difference_differenceEmpty extends TLGen_updates_Difference {}
            static class MessagesStorage {
                int pts=10,seq=2,date=3,qts=4,saved;
                int getLastSeqValue(){return seq;} void setLastSeqValue(int v){seq=v;}
                int getLastPtsValue(){return pts;} void setLastPtsValue(int v){pts=v;}
                int getLastDateValue(){return date;} void setLastDateValue(int v){date=v;}
                int getLastQtsValue(){return qts;} void setLastQtsValue(int v){qts=v;}
                void saveDiffParams(int s,int p,int d,int q){check(s==seq && p==pts && q==qts && d==date);saved=p;}
            }
            static class SharedConfig {static int pushType; static String pushString;}
            static class ApplicationLoader {
                static boolean mainInterfacePaused;
                static boolean isConnectedOrConnectingToWiFi(){return false;}
            }
            static class PushDiagnostics {static void record(String s){}}
            static class BuildVars {static boolean LOGS_ENABLED=false;}
            static class FileLog {static void d(String s){}}
            Sync notificationsPreferences=this;
            Sync edit(){return this;} void apply(){}
            Sync putLong(String k,long v){return this;} Sync putInt(String k,int v){return this;}
            Sync putString(String k,String v){return this;}
            interface RequestDelegate {void run(TLObject v,TLRPC.TL_error e);}
            List<RequestDelegate> requests=new ArrayList<>();
            int sendRequest(TLObject req,RequestDelegate callback){last=req; requests.add(callback);return requests.size();}
            void cancelRequest(int id,boolean server){check(!server);cancelled=id;}
            void registerForPush(int type,String key){}
            int getCurrentTime(){return 100;} void setIsUpdating(boolean b){updating=b;}
            Sync getUserConfig(){return this;} Sync getConnectionsManager(){return this;}
            boolean isBotAccount(){return bot;} long getClientUserId(){return userId;}
            MessagesStorage storage=new MessagesStorage(); MessagesStorage getMessagesStorage(){return storage;}
            void processUpdatesQueue(int index,int mode){queues|=1<<index;}
            int currentAccount,botSyncGeneration,botSyncRequestId,cancelled,queues;
            long differenceStartedElapsed,userId=17;
            boolean gettingDifference,updatingState,getDifferenceFirstSync=true,bot=true,updating;
            TLObject last;
            Runnable apply;
            """ + methods + difference + """
            static void check(boolean b){if(!b)throw new AssertionError();}
            public static void main(String[] args) {
                Sync s=new Sync();
                s.restartBotDifference();
                var large=new TLGen_updates_Difference_differenceTooLong();
                s.requests.get(0).run(large,null);
                var retry=(TLMethod_updates_getDifference)s.last;
                check(retry.pts==10 && retry.pts_total_limit==0 && s.gettingDifference && s.updating);
                s.storage.qts=6;
                s.requests.get(1).run(large,null);
                check(s.requests.size()==2 && !s.gettingDifference && !s.updating && s.queues==7);
                check(s.storage.saved==90 && s.storage.qts==6 && s.storage.seq==2 && s.storage.date==3);
                s.restartBotDifference();
                s.restartBotDifference();
                check(s.cancelled==3 && ((TLMethod_updates_getDifference)s.last).pts==90);
                large.pts=500;
                s.requests.get(2).run(large,null); // stale success
                s.requests.get(2).run(null,new TLRPC.TL_error()); // stale failure
                check(s.storage.pts==90 && s.botSyncRequestId==4 && s.updating && s.gettingDifference);
                var slice=new TLGen_updates_Difference_differenceSlice();
                slice.intermediate_state.pts=101;
                s.requests.get(3).run(slice,null);
                s.restartBotDifference(); // don't cancel or replay a received, unapplied batch
                check(s.requests.size()==4 && s.cancelled==3);
                s.apply.run();
                check(s.requests.size()==5 && ((TLMethod_updates_getDifference)s.last).pts==101);
                large.pts=99;
                s.requests.get(4).run(large,null);
                check(!s.gettingDifference && s.storage.saved==101);
                s.restartBotDifference();
                s.requests.get(5).run(null,new TLRPC.TL_error());
                check(!s.updating && !s.gettingDifference);
                s.storage.pts=0;
                s.restartBotDifference();
                check(s.last instanceof TLMethod_updates_getState);
                s.restartBotDifference();
                s.requests.get(6).run(new TLGen_updates_State(),null);
                check(s.updatingState && s.storage.pts==0);
                s.requests.get(7).run(null,new TLRPC.TL_error());
                check(!s.updatingState && s.requests.size()==8);
                s.restartBotDifference();
                s.userId++;
                s.requests.get(8).run(new TLGen_updates_State(),null);
                check(s.storage.pts==0);
                s.bot=false; s.restartBotDifference();
                check(s.requests.size()==9 && s.cancelled==7);
            }
        }""", "probe.Sync")


def test_bot_gap_timer_and_qts_persistence(tmp_path):
    source = (MESSENGER / "MessagesController.java").read_text("utf-8")
    tick = source[source.index("TLGen_User accountUser =", source.index("public void updateTimerProc()")):]
    tick = tick[:tick.index("if (!ignoreSetOnline")] + "status++; }" + tick[
        tick.index("if (accountUser != null) {"):tick.index("int currentServerTime =")]
    storage = (MESSENGER / "MessagesStorage.java").read_text("utf-8")
    save = storage[storage.index("private void saveDiffParamsInternal("):storage.index("public void saveDiffParams(")]
    run_java(tmp_path, [], {}, """
        import java.util.*;
        class Timer {
            static class TLGen_User {boolean bot=true;}
            static class BuildVars {static boolean LOGS_ENABLED=false;}
            static class FileLog {static void d(String s){}}
            Timer getUserConfig(){return this;} TLGen_User user=new TLGen_User(); TLGen_User getCurrentUser(){return user;}
            int status,queues;
            boolean gettingDifference=true,updatingState;
            Timer gettingDifferenceChannels=this;
            boolean get(long key,boolean fallback){return key==11L && gettingDifference;}
            ArrayList<Long> channels=new ArrayList<>(List.of(11L,22L,33L));
            Timer updatesQueueChannels=this;
            int size(){return channels.size();} long keyAt(int i){return channels.get(i);}
            Map<Long,Long> updatesStartWaitTimeChannels=Map.of(11L,1L,22L,9999L,33L,1L);
            void processChannelsUpdatesQueue(long key,int mode){channels.remove(Long.valueOf(key));}
            long getUpdatesStartTime(int index){return index==1?9999:1;}
            void processUpdatesQueue(int index,int mode){queues|=1<<index;}
            void tick(long currentTime){""" + tick + """}
            int lastSavedSeq,lastSavedPts,lastSavedDate,lastSavedQts,lastQtsValue,writes;
            Timer database=this;
            class SQLitePreparedStatement {void bindInteger(int i,int v){} void step(){writes++;} void dispose(){}}
            SQLitePreparedStatement executeFast(String s){return new SQLitePreparedStatement();}
            void checkSQLException(Exception e){throw new AssertionError(e);}
            """ + save + """
            public static void main(String[] args){
                var t=new Timer();
                t.tick(10000);
                if(t.status!=0 || t.queues!=0 || !t.channels.equals(List.of(11L,22L)))throw new AssertionError();
                t.gettingDifference=false;
                t.tick(10000);
                if(t.status!=0 || t.queues!=5 || !t.channels.equals(List.of(22L)))throw new AssertionError();
                t.user.bot=false; t.tick(12000);
                if(t.status!=1 || t.queues!=7 || !t.channels.isEmpty())throw new AssertionError();
                t.saveDiffParamsInternal(1,2,3,4);
                t.lastQtsValue=5;
                t.saveDiffParamsInternal(1,2,3,5);
                t.saveDiffParamsInternal(1,2,3,5);
                if(t.writes!=2 || t.lastSavedQts!=5)throw new AssertionError();
            }
        }""", "probe.Timer")
