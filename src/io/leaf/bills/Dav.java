package io.leaf.bills;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.util.*;

final class Dav {
    static final String NAME="qingye-v1.bin";
    static final String NUTSTORE="https://dav.jianguoyun.com/dav/Qingye/";
    static final String NUT_ROOT="https://dav.jianguoyun.com/dav/";
    static final int LIMIT=17*1024*1024;
    static final SecureRandom RNG=new SecureRandom();
    static byte[] readLimited(InputStream input)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] block=new byte[8192];int n;
        while((n=input.read(block))!=-1){
            if(out.size()+n>LIMIT)throw new IOException("远端账本超过 17 MB，请检查文件");
            out.write(block,0,n);
        }
        return out.toByteArray();
    }
    static final byte[] HEADER={'Q','Y','D','1'};
    static final byte[] JSON_HEADER={'Q','Y','J','1'};
    static final class Settings {
        final String base,user,password,passphrase,path;
        final boolean auto;
        Settings(String url,String user,String pwd,String secret,boolean auto)throws IOException{
            this(url,user,pwd,secret,auto,"");
        }
        static Settings direct(String file,String user,String pwd,boolean auto)throws IOException{
            return json(NUT_ROOT,file,user,pwd,"",auto);
        }
        static String directory(String url)throws IOException{
            try{
                URI u=new URI(url.trim().replace(" ","%20"));
                if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getRawUserInfo()!=null||
                  u.getQuery()!=null||u.getFragment()!=null||u.getPort()==0||u.getPort()>65535||
                  u.getRawAuthority().endsWith(":")||u.getRawPath().matches("(?i).*%(?:2f|5c|0[ad]|00).*"))throw new Exception();
                for(String part:u.getPath().split("/"))if("..".equals(part)||".".equals(part))throw new Exception();
                String ascii=u.toASCIIString();
                return ascii.endsWith("/")?ascii:ascii+"/";
            }catch(Exception ex){throw new IOException("请填写有效的 HTTPS 目录地址，不能包含账号、查询参数或跳转路径");}
        }
        static Settings json(String url,String file,String user,String pwd,String secret,boolean auto)throws IOException{
            String dir=directory(url);
            String path=file.trim();
            if(dir.equals(NUT_ROOT)&&path.startsWith(NUT_ROOT))path=path.substring(NUT_ROOT.length());
            if(path.startsWith("/"))path=path.substring(1);
            if(path.length()>480||!path.toLowerCase(Locale.ROOT).endsWith(".json")||path.contains("://")||path.contains("\n")||path.contains("\r")
                ||path.matches(".*[\\\\?#%:\\p{Cntrl}].*"))throw new IOException("请填写相对路径，例如 账本/收支.json。加密时自动追加 .enc");
            for(String part:path.split("/",-1))if(part.trim().isEmpty()||part.equals(".")||part.equals("..")||!part.equals(part.trim()))
                throw new IOException("请检查目录层级和文件名");
            return new Settings(dir,user,pwd,secret,auto,path);
        }
        boolean direct(){return !path.isEmpty();}
        boolean encrypted(){return direct()&&!passphrase.isEmpty();}
        String filename(){return direct()?path+(encrypted()?".enc":""):NAME;}
        String target()throws IOException{
            if(!direct())return base+NAME;
            try{return base+new URI(null,null,"/"+filename(),null).toASCIIString().substring(1);}
            catch(URISyntaxException e){throw new IOException("WebDAV 文件路径格式错误");}
        }
        String binding(){return Book.hash(base+"\n"+user+"\n"+(direct()?filename():""));}
        static Settings form(Settings old,String url,String file,String user,String pwd,boolean encrypted,String key,String again,boolean auto)throws IOException{
            String dir=directory(url);
            boolean same=old!=null&&old.base.equals(dir)&&old.user.equals(user.trim());
            if(pwd.isEmpty()&&same)pwd=old.password;
            if(!encrypted)key="";
            else{
                if(!key.equals(again))throw new IOException("两次账本口令不一致");
                if(key.isEmpty()&&same&&old.encrypted()&&old.path.equals(json(dir,file,user,pwd,"",auto).path))key=old.passphrase;
                if(key.trim().isEmpty())throw new IOException("请设置独立的账本口令");
            }
            return json(dir,file,user,pwd,key,auto);
        }
        private Settings(String url,String user,String pwd,String secret,boolean auto,String file)throws IOException{
            this.path=file;
            this.base=directory(url);
            this.user=user.trim(); this.password=pwd; this.passphrase=secret;this.auto=auto;
            if(this.user.isEmpty()||pwd.isEmpty()||user.contains(":")||user.contains("\n")||user.contains("\r"))throw new IOException("请检查 WebDAV 用户名和应用密码");
            if((!direct()||encrypted())&&(secret.length()<12||secret.equals(pwd)))throw new IOException("账本口令至少 12 个字符，且应与 WebDAV 密码不同");
        }
        boolean nutstore(){
            URI u=URI.create(base);
            return "dav.jianguoyun.com".equalsIgnoreCase(u.getHost())&&(u.getPort()==-1||u.getPort()==443)
                &&u.getRawPath().startsWith("/dav/");
        }
        byte[] encode()throws IOException{
            ByteArrayOutputStream b=new ByteArrayOutputStream();DataOutputStream d=new DataOutputStream(b);
            d.writeUTF(base);d.writeUTF(user);d.writeUTF(password);d.writeUTF(passphrase);d.writeBoolean(auto);
            if(direct())d.writeUTF(path);
            return b.toByteArray();
        }
        static Settings decode(byte[] buf)throws IOException{
            DataInputStream d=new DataInputStream(new ByteArrayInputStream(buf));
            String url=d.readUTF(),user=d.readUTF(),pass=d.readUTF(),key=d.readUTF();boolean auto=d.readBoolean();
            if(d.available()==0)return new Settings(url,user,pass,key,auto);
            Settings result=json(url,d.readUTF(),user,pass,key,auto);
            if(d.available()!=0)throw new IOException("无法识别的 WebDAV 连接配置");
            return result;
        }
    }
    static byte[] random(int n){byte[] b=new byte[n];RNG.nextBytes(b);return b;}
    static SecretKey derive(String pass,byte[] salt)throws Exception{
        PBEKeySpec spec=new PBEKeySpec(pass.toCharArray(),salt,600000,256);
        try{return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(),"AES");}
        finally{spec.clearPassword();}
    }
    static byte[] seal(byte[] data,SecretKey key,byte[] salt)throws Exception{
        return seal(data,key,salt,HEADER);
    }
    private static byte[] seal(byte[] data,SecretKey key,byte[] salt,byte[] header)throws Exception{
        byte[] nonce=random(12);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,nonce));c.updateAAD(header);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(header);out.write(salt);out.write(nonce);out.write(c.doFinal(data));
        return out.toByteArray();
    }
    static class Packet {
        final byte[] salt,raw;
        final SecretKey key;
        Packet(byte[] b,String password)throws Exception{
            this(b,password,HEADER);
        }
        static Packet json(byte[] b,String password)throws Exception{
            if(password.isEmpty())throw new IOException("请输入加密 JSON 的独立账本口令");
            return new Packet(b,password,JSON_HEADER);
        }
        byte[] sealJson(byte[] plain)throws Exception{return seal(plain,key,salt,JSON_HEADER);}
        private Packet(byte[] b,String password,byte[] header)throws Exception{
            if(b==null){salt=random(16);key=derive(password,salt);raw=null;return;}
            if(b.length<48||!Arrays.equals(header,Arrays.copyOf(b,4)))throw new IOException("远端文件格式不符，已停止写入");
            salt=Arrays.copyOfRange(b,4,20);key=derive(password,salt);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,b,20,12));c.updateAAD(header);
            try{raw=c.doFinal(b,32,b.length-32);}
            catch(GeneralSecurityException e){throw new IOException("账本口令不匹配或密文损坏，未覆盖云端");}
        }
    }
    static class Get {
        byte[] data;String etag;
        Get(byte[] data,String etag){this.data=data;this.etag=etag;}
    }
    interface Transport {
        Get get()throws Exception;
        boolean put(byte[] bytes,String etag)throws Exception;
        boolean nutstore();
        default Settings settings(){return null;}
        default Get original()throws Exception{throw new IOException("无法读取初始 JSON");}
    }
    static final class UncertainWrite extends IOException {
        UncertainWrite(IOException cause){super("未能确认上传结果，请核对远端文件并重新预览",cause);}
    }
    static class Http implements Transport {
        final Settings cfg;
        Http(Settings cfg){this.cfg=cfg;}
        public Settings settings(){return cfg;}
        public Get original()throws IOException{
            if(!cfg.encrypted())throw new IOException("仅首次建立加密文件可读取初始 JSON");
            return new Http(Settings.json(cfg.base,cfg.path,cfg.user,cfg.password,"",false)).get();
        }
        URL target()throws IOException{return new URL(cfg.target());}
        public boolean nutstore(){return cfg.nutstore();}
        HttpURLConnection open(String method)throws IOException{
            HttpURLConnection c=(HttpURLConnection)target().openConnection();
            c.setRequestMethod(method);c.setInstanceFollowRedirects(false);c.setUseCaches(false);
            c.setConnectTimeout(15000);c.setReadTimeout(35000);
            c.setRequestProperty("Authorization","Basic "+Base64.getEncoder().encodeToString(
                (cfg.user+":"+cfg.password).getBytes(StandardCharsets.UTF_8)));
            c.setRequestProperty("Accept-Encoding","identity");c.setRequestProperty("Cache-Control","no-cache");
            return c;
        }
        IOException failure(int code){
            if(nutstore()){
                if(code==401)return new IOException("坚果云 401 · 请核对账号和第三方应用密码，勿填登录密码");
                if(code==403)return new IOException("坚果云 403 · 检查文件夹、访问权限及本月流量");
                if(code==404||code==409)return new IOException("坚果云 "+code+" · 请检查文件名与同步目录");
                if(code==429)return new IOException("坚果云访问频率受限，请稍后重试");
            }
            return new IOException("WebDAV "+code+" · "+(code==401||code==403?"检查账号、应用密码和读写权限":
                code>=300&&code<400?"请直接填写最终地址，不跟随跳转":
                code==409||code==404?"请先创建对应的云端目录":"检查目录和服务器响应"));
        }
        public Get get()throws IOException{
            HttpURLConnection c=open("GET");
            boolean finished=false;
            try{
                int code=c.getResponseCode();
                if(code==404){
                    try(InputStream error=c.getErrorStream()){
                        if(error!=null)readLimited(error);
                    }
                    finished=true;return new Get(null,null);
                }
                if(code!=200)throw failure(code);
                String tag=c.getHeaderField("ETag");
                try(InputStream in=c.getInputStream()){
                    Get g=new Get(readLimited(in),tag);finished=true;return g;
                }
            }finally{if(!finished)c.disconnect();}
        }
        public boolean put(byte[] data,String tag)throws IOException{
            if(cfg.direct()&&!cfg.encrypted()&&tag==null)throw new IOException("禁止创建或盲写 JSON，请先确认云端版本");
            HttpURLConnection c=open("PUT");
            try{
                c.setDoOutput(true);
                // Fixed-length streaming cannot reconnect when a pooled socket goes stale after
                // a 404. Use URLConnection's buffered mode for size-limited conditional JSON PUTs.
                if(!cfg.direct())c.setFixedLengthStreamingMode(data.length);
                c.setRequestProperty("Content-Type",cfg.direct()&&!cfg.encrypted()?"application/json; charset=utf-8":"application/octet-stream");
                if(tag==null)c.setRequestProperty("If-None-Match","*");
                else c.setRequestProperty("If-Match",tag);
                int code;
                try{
                    try(OutputStream out=c.getOutputStream()){out.write(data);}
                    code=c.getResponseCode();
                }catch(IOException ex){
                    throw new UncertainWrite(ex);
                }
                if(code==412)return false;
                if(code!=200&&code!=201&&code!=204)throw failure(code);
                return true;
            }finally{c.disconnect();}
        }
    }
    static String version(String tag,boolean nutstore)throws IOException{
        if(tag!=null&&tag.matches("\"[^\"\\r\\n]+\"")){
            if(!nutstore)return tag;
            tag=tag.substring(1,tag.length()-1);
        }
        // Nutstore's If-Match syntax uses a single, unquoted, opaque value.
        // Never forward weak validators, a wildcard, lists or control characters.
        if(nutstore&&tag!=null&&tag.matches("[A-Za-z0-9._~+=:/-]{1,256}")&&!tag.startsWith("W/"))return tag;
        throw new IOException("远端缺少有效的文件版本号，已停止覆盖");
    }
    static String fingerprint(Book.Row row){
        if(row==null)return "-";
        return Book.hash(row.id+"|"+row.time+"|"+row.fen+"|"+row.direction()+"|"+row.category.length()+":"+row.category+row.detail);
    }
    static final class Conflict extends IOException{
        final String signature;
        Conflict(int count,String signature){
            super("手机和云端同时修改了 "+count+" 笔流水，已暂停。请在「云端同步」点立即同步并选择保留版本。");
            this.signature=signature;
        }
    }
    static void guard(Book phone,Book cloud,Map<String,String> dirty,String choice)throws IOException{
        TreeSet<String> collisions=new TreeSet<>();
        StringBuilder summary=new StringBuilder();
        for(String id:new TreeSet<>(dirty.keySet())){
            Book.Row a=phone.rows.get(id),b=cloud.rows.get(id);
            if(a==null||b==null||!a.local()||!b.local())continue;
            String left=fingerprint(a),right=fingerprint(b),was=dirty.get(id);
            if(left.equals(right))continue;
            if(left.equals(was)){b.edit=Math.max(b.edit,a.edit+1);continue;}
            if(right.equals(was)){a.edit=Math.max(a.edit,b.edit+1);continue;}
            collisions.add(id);summary.append(left).append(right);
        }
        if(collisions.isEmpty())return;
        String signature=Book.hash(summary.toString());
        boolean keepPhone=("phone/"+signature).equals(choice);
        if(!keepPhone&&!("cloud/"+signature).equals(choice))throw new Conflict(collisions.size(),signature);
        for(String id:collisions){
            Book.Row a=phone.rows.get(id),b=cloud.rows.get(id);
            if(keepPhone)a.edit=Math.max(a.edit,b.edit+1);else b.edit=Math.max(b.edit,a.edit+1);
        }
    }
    static Book sync(Book local,Transport http,String pass)throws Exception{
        return sync(local,http,pass,Collections.emptyMap(),"");
    }
    static Book sync(Book local,Transport http,String pass,Map<String,String> dirty,String choice)throws Exception{
        boolean nut=http.nutstore();
        boolean seen=false;
        for(int retry=0;retry<3;retry++){
            Get remote=http.get();
            if(remote.data==null&&seen)throw new IOException("同步期间远端文件消失，已停止写入");
            if(remote.data!=null)seen=true;
            Packet p=new Packet(remote.data,pass);
            Book merged=Book.decode(local.encode());
            if(p.raw!=null){
                Book cloud=Book.decode(p.raw);
                guard(merged,cloud,dirty,choice);merged.merge(cloud);
            }
            byte[] data=merged.encode();
            if(Arrays.equals(p.raw,data))return merged;
            String tag=p.raw==null?null:version(remote.etag,nut);
            byte[] sealed=seal(data,p.key,p.salt);
            // Some Nutstore servers ignore If-None-Match on creation. Recheck
            // immediately before the first upload, then verify every write.
            if(nut&&tag==null&&http.get().data!=null){seen=true;continue;}
            if(!http.put(sealed,tag))continue;
            if(!nut)return merged;
            Get readback=http.get();
            if(!Arrays.equals(readback.data,sealed))
                throw new IOException("坚果云回读与本次上传不一致，请停止其他设备写入后重新同步");
            return merged;
        }
        throw new IOException("另一设备正在更新账本，请稍后同步");
    }
}
