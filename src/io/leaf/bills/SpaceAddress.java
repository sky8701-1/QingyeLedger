package io.leaf.bills;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** The saved entry URL and the exact origin allowed to navigate the space. */
final class SpaceAddress {
    final String url,address,port,authority;
    final boolean cleartext;
    private final String host;
    private final int effectivePort;

    static SpaceAddress parse(String address,String port){
        String text=address.trim();
        if(text.isEmpty())throw new IllegalArgumentException("请填写网页地址");
        if(!text.contains("://"))text="https://"+text;
        SpaceAddress result=new SpaceAddress(text,port.trim());
        if(result.url.length()>4096)throw new IllegalArgumentException("完整网址最长 4096 个字符");
        return result;
    }

    private SpaceAddress(String text,String override){
        IllegalArgumentException invalid=new IllegalArgumentException("请输入有效的 HTTP 或 HTTPS 网址，不要包含账号或密码");
        URI uri;
        try{uri=new URI(text);}catch(URISyntaxException e){throw invalid;}
        cleartext="http".equalsIgnoreCase(uri.getScheme());
        if((!cleartext&&!"https".equalsIgnoreCase(uri.getScheme()))||uri.getHost()==null
            ||uri.getRawUserInfo()!=null||text.indexOf('\\')>=0)throw invalid;
        host=uri.getHost().toLowerCase(Locale.ROOT);
        int number=uri.getPort();
        String raw=host+(number==-1?"":":"+number);
        if(!raw.equalsIgnoreCase(uri.getRawAuthority()))throw invalid;
        if(!override.isEmpty()){
            if(!override.matches("[0-9]{1,5}"))throw new IllegalArgumentException("端口应为 1 到 65535 的整数");
            int separate=Integer.parseInt(override);
            if(number!=-1&&number!=separate)throw new IllegalArgumentException("网址和端口栏中的端口不一致，请只保留一个");
            number=separate;
        }
        if(number==0||number>65535)throw new IllegalArgumentException("端口应为 1 到 65535 的整数");
        effectivePort=number==-1?(cleartext?80:443):number;
        port=number==-1?"":String.valueOf(number);
        authority=host+(port.isEmpty()?"":":"+port);
        String scheme=cleartext?"http://":"https://";
        String tail=text.substring(scheme.length()+raw.length());
        address=scheme+host+tail;
        url=scheme+authority+tail;
    }

    boolean allows(String url){
        try{
            SpaceAddress next=new SpaceAddress(url,"");
            return cleartext==next.cleartext&&host.equals(next.host)&&effectivePort==next.effectivePort;
        }catch(IllegalArgumentException e){return false;}
    }
}
