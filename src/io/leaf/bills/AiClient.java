package io.leaf.bills;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** OpenAI-compatible chat completions. The caller owns prompt construction and Vault storage. */
final class AiClient {
    static final int DEEPSEEK=0,CUSTOM=1,LOCAL=2;
    static final String DEEP_BASE="https://api.deepseek.com",DEEP_MODEL="deepseek-flash";
    static final String LOCAL_BASE="http://10.0.2.2:11434/v1",LOCAL_MODEL="qwen2.5:7b";
    private static final String CHAT="/chat/completions";
    private static final int MAGIC=0x51414931,LIMIT=256*1024;

    static final class Config {
        final int provider;
        final String base,model,key;
        final boolean enabled,onlyUnknown;

        Config(int provider,String base,String model,String key,boolean enabled,boolean onlyUnknown){
            this.provider=provider;this.base=base;this.model=model;this.key=key;
            this.enabled=enabled;this.onlyUnknown=onlyUnknown;
        }

        String endpoint()throws IOException{
            if(provider==DEEPSEEK){
                if(!DEEP_BASE.equals(base))throw new IOException("请使用固定的 DeepSeek 服务地址");
                return DEEP_BASE+CHAT;
            }
            if(provider!=LOCAL&&provider!=CUSTOM)throw new IOException("请选择有效的模型服务");
            IOException invalid=new IOException(provider==LOCAL?
                "本地模型仅支持 HTTP，主机限 10.0.2.2、localhost 或 127.0.0.1":
                "请填写有效的 HTTPS 地址，不能包含账号、查询参数或片段");
            if(base==null||base.length()>2048)throw invalid;
            URI u;
            try{u=new URI(base);}catch(URISyntaxException ex){throw invalid;}
            String scheme=provider==LOCAL?"http":"https";
            int port=u.getPort();
            if(!scheme.equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getRawUserInfo()!=null||
                u.getRawQuery()!=null||u.getRawFragment()!=null||port==0||port>65535)throw invalid;
            String host=u.getHost().toLowerCase(Locale.ROOT);
            if(provider==LOCAL&&!host.equals("localhost")&&!host.equals("127.0.0.1")&&!host.equals("10.0.2.2"))throw invalid;
            String authority=host+(port==-1?"":":"+port),path=u.getRawPath();
            if(!authority.equalsIgnoreCase(u.getRawAuthority())||!path.matches("[a-zA-Z0-9._~/-]*")||path.contains("//"))throw invalid;
            for(String part:path.split("/"))if(part.equals(".")||part.equals(".."))throw invalid;
            if(path.endsWith("/"))path=path.substring(0,path.length()-1);
            return scheme+"://"+authority+path+(path.endsWith(CHAT)?"":CHAT);
        }

        void validate()throws IOException{
            endpoint();
            if(model==null||model.trim().isEmpty()||model.length()>256||!model.matches("[^\\p{Cc}\\p{Cf}]+"))
                throw new IOException("请填写有效的模型名称，最多 256 个字符");
            if(key==null||key.length()>4096||!key.matches("[!-~]*"))throw new IOException("请检查 API 密钥格式");
            if(provider==DEEPSEEK&&enabled&&key.isEmpty())throw new IOException("请填写 DeepSeek API 密钥");
            if(provider==LOCAL&&!key.isEmpty())throw new IOException("本地模型不支持发送密钥");
        }

        byte[] encode()throws IOException{
            validate();
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(bytes);
            out.writeInt(MAGIC);out.writeByte(provider);out.writeByte((enabled?1:0)|(onlyUnknown?2:0));
            out.writeUTF(base);out.writeUTF(model);out.writeUTF(key);
            return bytes.toByteArray();
        }

        static Config decode(byte[] raw)throws IOException{
            if(raw==null)return new Config(DEEPSEEK,DEEP_BASE,DEEP_MODEL,"",false,true);
            DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw));
            IOException invalid=new IOException("模型设置格式异常，请重新配置");
            if(in.readInt()!=MAGIC)throw invalid;
            int provider=in.readUnsignedByte(),flags=in.readUnsignedByte();
            Config result=new Config(provider,in.readUTF(),in.readUTF(),in.readUTF(),(flags&1)!=0,(flags&2)!=0);
            if(flags>3||in.available()!=0)throw invalid;
            result.validate();
            return result;
        }
    }

    static String post(Config config,String json)throws IOException{
        config.validate();
        if(!config.enabled)throw new IOException("模型服务未开启");
        byte[] body=json.getBytes(StandardCharsets.UTF_8);
        if(body.length==0||body.length>LIMIT)throw new IOException("模型请求长度异常");
        HttpURLConnection c=null;
        String error="无法连接模型服务，请检查地址和网络";
        try{
            URL url=new URL(config.endpoint());
            c=(HttpURLConnection)(config.provider==LOCAL?url.openConnection(Proxy.NO_PROXY):url.openConnection());
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);
            c.setConnectTimeout(10000);c.setReadTimeout(45000);
            c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(body.length);
            c.setRequestProperty("Content-Type","application/json; charset=utf-8");
            c.setRequestProperty("Accept","application/json");
            c.setRequestProperty("Accept-Encoding","identity");
            c.setRequestProperty("Cache-Control","no-store");
            if(!config.key.isEmpty())c.setRequestProperty("Authorization","Bearer "+config.key);
            try(OutputStream out=c.getOutputStream()){out.write(body);}
            int status=c.getResponseCode();
            if(status>=200&&status<300){
                error="模型响应异常或超过 256 KB";
                long length=c.getContentLengthLong();
                if(length<=LIMIT)try(InputStream in=c.getInputStream()){
                    byte[] data=Bills.bytes(in,LIMIT);
                    if(data.length>0&&(length<0||data.length==length))return new String(data,StandardCharsets.UTF_8);
                }
            }else if(status>=300&&status<400)error="模型服务要求跳转，请直接填写最终地址";
            else if(status==401||status==403)error="模型服务拒绝访问，请检查密钥和权限";
            else if(status==429)error="模型服务请求过多或额度不足";
            else error="模型请求失败，请检查地址与模型名称（HTTP "+status+"）";
        }catch(SocketTimeoutException ex){error="模型服务超时，请稍后再试";}
        catch(IOException|RuntimeException ex){
            // Network exceptions may contain credentials, addresses or remote content.
        }finally{if(c!=null)c.disconnect();}
        throw new IOException(error);
    }
}
