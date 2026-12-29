package io.leaf.bills;

import java.time.YearMonth;
import java.util.*;

/** In-memory examples are never added to Book, exported, edited or synced. */
final class StatsDemo {
    static List<Book.Row> rows(YearMonth anchor){
        List<Book.Row> rows=new ArrayList<>();
        YearMonth start=anchor.withMonth(1).minusYears(1);
        String[] shops={"美团外卖","滴滴出行","星河超市","京东商城","青叶书店","瑞幸咖啡","城市地铁","阳光药房"};
        int[] base={3600,2500,8600,19900,4800,1800,450,5600};
        for(int i=0;i<24;i++){
            YearMonth month=start.plusMonths(i);
            Random rng=new Random(month.getYear()*12L+month.getMonthValue());
            add(rows,month,5,"工资到账",780000+rng.nextInt(1600)*100L,true,false);
            add(rows,month,18,"兼职收入",45000+rng.nextInt(500)*100L,true,false);
            add(rows,month,9,"商品退款",1800+rng.nextInt(48)*100L,false,true);
            for(int day=1;day<=month.lengthOfMonth();day++){
                if(day%7==0)continue;
                int j=day<=shops.length?day-1:rng.nextInt(shops.length);
                add(rows,month,day,shops[j],base[j]/2+rng.nextInt(base[j]),false,false);
                if(day%3==1)add(rows,month,day,"街角餐厅",3200+rng.nextInt(5000),false,false);
            }
        }
        rows.sort(Comparator.comparingLong((Book.Row row)->row.time).reversed());
        return rows;
    }

    private static void add(List<Book.Row> rows,YearMonth month,int day,String name,long fen,boolean income,boolean refund){
        long time=month.atDay(day).atTime(12,0).atZone(Book.ZONE).toEpochSecond();
        Book.Row row=new Book.Row("demo-"+rows.size(),Book.OTHER,time,fen,refund,false,name,"","","示例","",0);
        row.income=income;
        rows.add(row);
    }
}
