package io.leaf.bills;

import java.io.*;
import java.util.*;

/** Local merchant preferences. Vault encrypts these separately from the ledger. */
final class CategoryMemory {
    static final String FILE="category_memory";
    private static final int MAGIC=0x51434d31,MAX=1000;

    static boolean valid(String category){
        return !category.isEmpty()&&category.equals(Book.clean(category,50))&&
            !"退款".equals(category)&&!"退费".equals(category)&&!Rules.sensitive(category);
    }

    private static void check(String key,String value)throws IOException{
        if(!(key.startsWith("收入|")||key.startsWith("支出|"))||key.length()<=3||key.length()>256||
            Rules.sensitive(key)||!valid(value))throw new IOException("请检查商户和分类名称");
    }

    static byte[] encode(Map<String,String> rules)throws IOException{
        if(rules.size()>MAX)throw new IOException("最多记住 1000 个分类，请先移除不用的记忆");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(MAGIC);out.writeInt(rules.size());
        for(Map.Entry<String,String> e:rules.entrySet()){
            check(e.getKey(),e.getValue());
            out.writeUTF(e.getKey());out.writeUTF(e.getValue());
        }
        out.flush();
        return bytes.toByteArray();
    }

    static Map<String,String> decode(byte[] raw)throws IOException{
        Map<String,String> result=new LinkedHashMap<>();
        if(raw==null)return result;
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw));
        if(in.readInt()!=MAGIC)throw new IOException("分类记忆格式异常");
        int count=in.readInt();
        if(count<0||count>MAX)throw new IOException("分类记忆数量异常");
        for(int i=0;i<count;i++){
            String key=in.readUTF(),value=in.readUTF();
            check(key,value);
            if(result.put(key,value)!=null)throw new IOException("分类记忆重复");
        }
        if(in.available()!=0)throw new IOException("分类记忆内容异常");
        return result;
    }
}
