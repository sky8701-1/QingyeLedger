package io.leaf.bills;

import android.app.job.*;
import android.content.*;
import android.os.*;

public final class SyncJob extends JobService {
    private static final int ID=71203;
    static void schedule(Context c,boolean enable){
        JobScheduler scheduler=c.getSystemService(JobScheduler.class);
        if(!enable){scheduler.cancel(ID);return;}
        JobInfo job=new JobInfo.Builder(ID,new ComponentName(c,SyncJob.class)).setPersisted(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(Vault.info(c).getBoolean("frequent",false)?15L*60*1000:6L*60*60*1000).build();
        if(scheduler.schedule(job)!=JobScheduler.RESULT_SUCCESS)Vault.report(c,"系统未接受定时任务，请手动同步");
    }
    private volatile JobParameters active;
    public boolean onStartJob(JobParameters params){
        active=params;Context c=getApplicationContext();
        Vault.NET.execute(()->{
            if(active!=params)return;
            try{Vault.sync(c,true);}catch(Exception ex){Vault.report(c,Vault.message(ex));}
            new Handler(Looper.getMainLooper()).post(()->{
                if(active==params){active=null;jobFinished(params,false);}
            });
        });
        return true;
    }
    public boolean onStopJob(JobParameters params){active=null;return false;}
}
