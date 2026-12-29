package io.leaf.bills;

import static io.leaf.bills.Check.ok;

final class SpaceAddressCheck {
    static void run()throws Exception{
        SpaceAddress http=SpaceAddress.parse(" http://192.0.2.8/dashboard/ "," 8090 ");
        ok(http.url.equals("http://192.0.2.8:8090/dashboard/")&&http.cleartext
            &&http.address.equals("http://192.0.2.8/dashboard/")&&http.port.equals("8090"),
            "split IP, port and path open the user's HTTP site and can be edited independently");
        ok(SpaceAddress.parse(http.url,"").url.equals(http.url)
            &&SpaceAddress.parse(http.address,http.port).url.equals(http.url),"pasted and saved space URL round trip");
        ok(http.allows("http://192.0.2.8:8090/sub?q=1#view"),"same-origin subpage can navigate");
        for(String blocked:new String[]{"http://192.0.2.8/","http://192.0.2.8:8091/",
                "https://192.0.2.8:8090/","http://192.0.2.8.example:8090/",
                "http://192.0.2.8:8090@other.example/","http://other.example@192.0.2.8:8090/",
                "//192.0.2.8:8090/","content://io.leaf.bills/x","file:///data/data/io.leaf.bills/",
                "intent://launch","javascript:alert(1)","data:text/html,example","about:blank","bad url"})
            ok(!http.allows(blocked),"space blocks foreign or unsafe navigation "+blocked);
        SpaceAddress https=SpaceAddress.parse("Site.Example/tools%20here/#/main","");
        ok(!https.cleartext&&https.url.equals("https://site.example/tools%20here/#/main")
            &&https.port.isEmpty()&&https.allows("https://SITE.example:443/other"),
            "bare hosts default to HTTPS, preserve encoded paths, compare effective ports");
        ok(SpaceAddress.parse("http://site.example:80","").allows("http://site.example/"),
            "implicit HTTP default port matches explicit port");
        ok(SpaceAddress.parse("https://[2001:db8::8]/a","65535").url.equals("https://[2001:db8::8]:65535/a"),
            "IPv6 literals and highest usable port");
        ok(SpaceAddress.parse("192.0.2.9:8443/one?mode=2","8443").url.equals("https://192.0.2.9:8443/one?mode=2"),
            "pasted port is never appended twice");
        for(String bad:new String[]{"","https://","https:///missing","http://username:password@site.example",
                "javascript:alert(1)","ftp://site.example/","content://site.example","file:///x",
                "http://site.example:0","http://site.example:","http://site.example:65536","http://site.example:x",
                "http://site.example\\@other.example","http://site.example\n/path","https://site.example%40other.example"})
            reject(bad,"");
        for(String bad:new String[]{"0","-1","65536","+123","8080/path","9999999999999999"})
            reject("http://192.0.2.8",bad);
        reject("http://192.0.2.8:8090","8080");
        // A saved URL must still be readable after adding the default scheme and port.
        reject("example.com/"+new String(new char[4080]).replace('\0','x'),"9090");
    }

    private static void reject(String address,String port){
        try{SpaceAddress.parse(address,port);}
        catch(IllegalArgumentException expected){ok(true,"invalid space address or port rejected");return;}
        throw new AssertionError("unexpected space URL accepted: "+address+" / "+port);
    }
}
