package io.leaf.bills;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import static io.leaf.bills.AiClient.*;
import static io.leaf.bills.Check.failure;
import static io.leaf.bills.Check.ok;

final class AiClientCheck {
    private static final String KEY="synthetic-token",REQUEST="{\"sample\":\"虚构商户\"}";

    private static Config custom(String base){
        return new Config(CUSTOM,base,"org/classifier","",true,false);
    }
    private static Config local(String base){
        return new Config(LOCAL,base,LOCAL_MODEL,"",true,true);
    }

    static void run(boolean offline)throws Exception{
        Config defaults=Config.decode(null);
        ok(!defaults.enabled&&defaults.onlyUnknown&&defaults.provider==DEEPSEEK&&defaults.key.isEmpty()&&
            defaults.model.equals(DEEP_MODEL)&&!Config.decode(defaults.encode()).enabled,"AI defaults off, no key required until enabled");
        failure(()->post(defaults,REQUEST),"disabled model cannot send requests");
        Config deep=new Config(DEEPSEEK,DEEP_BASE,DEEP_MODEL,KEY,true,false);
        byte[] encoded=deep.encode();
        Config copy=Config.decode(encoded);
        ok(copy.enabled&&!copy.onlyUnknown&&copy.key.equals(KEY)&&copy.endpoint().equals(DEEP_BASE+"/chat/completions"),
            "DeepSeek configuration round trip");
        failure(()->Config.decode(Arrays.copyOf(encoded,encoded.length-1)),"truncated AI settings rejected");
        failure(()->Config.decode(Arrays.copyOf(encoded,encoded.length+1)),"trailing AI settings data rejected");
        failure(()->new Config(DEEPSEEK,DEEP_BASE,DEEP_MODEL,"",true,true).validate(),"DeepSeek requires a key");
        failure(()->new Config(DEEPSEEK,DEEP_BASE+".example",DEEP_MODEL,KEY,true,true).validate(),"DeepSeek origin pinned");
        failure(()->new Config(CUSTOM,DEEP_BASE,"",KEY,true,true).validate(),"model name required");
        failure(()->new Config(CUSTOM,DEEP_BASE,"model",KEY+"\r\nX: a",true,true).validate(),"key cannot inject headers");
        failure(()->new Config(LOCAL,LOCAL_BASE,LOCAL_MODEL,KEY,true,true).validate(),"no local key");
        failure(()->new Config(3,LOCAL_BASE,LOCAL_MODEL,"",true,true).validate(),"invalid provider rejected");
        String api="https://models.example:8443/team/v1";
        String endpoint=api+"/chat/completions";
        ok(custom(api+"/").endpoint().equals(endpoint)&&Config.decode(custom(endpoint).encode()).endpoint().equals(endpoint),
            "custom base and full endpoint, optional key");
        ok(local(LOCAL_BASE).endpoint().equals(LOCAL_BASE+"/chat/completions")&&
            local("http://localhost:1234/v1").endpoint().equals("http://localhost:1234/v1/chat/completions"),
            "emulator and localhost services");
        for(String bad:new String[]{"http://example.org/v1","https://u:p@example.org","https://example.org?x=1",
            "https://example.org#x",api+"/../v1",api+"/%2e%2e",api+"/%2f",api+"/%0d%0a",api+"//v1",
            "https://example.org:","https://example.org:0","https://example.org:65536","https:///missing-host"})
            failure(()->custom(bad).validate(),"invalid custom AI endpoint rejected");
        for(String bad:new String[]{"http://10.0.2.2.example","http://localhost@other.example","http://127.0.0.2",
            "http://[::1]","http://192.168.1.2","https://localhost","http://localhost:9000/v1?x"})
            failure(()->local(bad).validate(),"local model restricted to allowed HTTP hosts");
        if(!offline)http();
    }

    // Exercise the actual transport, credentials and parser with only synthetic data.
    static void https(HttpsServer server)throws Exception{
        String base="https://127.0.0.1:"+server.getAddress().getPort()+"/models/v1";
        Config config=new Config(CUSTOM,base,"org/classifier",KEY,true,true);
        AiPrompt prompt=AiPrompt.prepare("青叶宠物店","猫粮 38.20 元",false);
        String body=prompt.json(config.model,false);
        server.createContext("/models/v1/chat/completions",x->{
            try{
                String data=new String(Bills.bytes(x.getRequestBody(),8192),StandardCharsets.UTF_8);
                if(!"POST".equals(x.getRequestMethod())||!("Bearer "+KEY).equals(x.getRequestHeaders().getFirst("Authorization"))
                    ||!body.equals(data)||data.contains("38.20")||data.contains(KEY)){x.sendResponseHeaders(400,-1);return;}
                byte[] answer=("{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\","+
                    "\"content\":\"{\\\"category\\\":\\\"宠物\\\",\\\"confidence\\\":0.91}\"}}]}").getBytes(StandardCharsets.UTF_8);
                x.sendResponseHeaders(200,answer.length);x.getResponseBody().write(answer);
            }finally{x.close();}
        });
        AiPrompt.Result result=prompt.parse(post(config,body));
        ok(result.category.equals("宠物")&&result.confidence==.91,"custom HTTPS bearer, reviewed description and response round trip");
    }

    private static void http()throws Exception{
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        String root="http://127.0.0.1:"+server.getAddress().getPort();
        AtomicBoolean followed=new AtomicBoolean();
        String reply="{\"choices\":[{\"message\":{\"content\":\"餐饮\"}}]}";
        server.createContext("/",x->{
            try{
                String path=x.getRequestURI().getPath();
                String body=new String(Bills.bytes(x.getRequestBody(),4096),StandardCharsets.UTF_8);
                if(path.equals("/target"))followed.set(true);
                if(path.startsWith("/redirect")){
                    x.getResponseHeaders().set("Location",root+"/target");
                    x.sendResponseHeaders(307,-1);
                    return;
                }
                boolean valid=path.equals("/v1/chat/completions")&&"POST".equals(x.getRequestMethod())&&
                    !x.getRequestHeaders().containsKey("Authorization")&&REQUEST.equals(body)&&
                    x.getRequestHeaders().getFirst("Content-Type").startsWith("application/json");
                boolean huge=path.startsWith("/huge");
                byte[] data=huge?new byte[300*1024]:(valid?reply:KEY+REQUEST).getBytes(StandardCharsets.UTF_8);
                x.sendResponseHeaders(valid||huge?200:401,huge?0:data.length);
                x.getResponseBody().write(data);
            }finally{x.close();}
        });
        server.start();
        try{
            ok(reply.equals(post(local(root+"/v1"),REQUEST)),"local model receives exact UTF-8 POST, no authorization, full JSON reply");
            failure(()->post(local(root+"/redirect"),REQUEST),"redirect response rejected");
            ok(!followed.get(),"redirect destination never contacted");
            failure(()->post(local(root+"/huge"),REQUEST),"oversized chunked model response rejected");
            try{post(local(root+"/error"),REQUEST);throw new AssertionError("HTTP error accepted");}
            catch(IOException e){
                ok(e.getCause()==null&&!e.getMessage().contains(KEY)&&!e.getMessage().contains("虚构商户"),
                    "HTTP errors do not expose request or response data");
            }
        }finally{server.stop(0);}
    }
}
