package io.leaf.bills;

import java.time.YearMonth;
import java.util.*;
import static io.leaf.bills.Check.ok;

final class StatsCheck {
    static void run()throws Exception{
        YearMonth feb=YearMonth.of(2024,2);
        Bills data=new Bills();
        data.local("old","2023-12-31","income","奖金","","3.00",null);
        data.local("jan1","2024-01-01","expense","交通","","1.01",null);
        data.local("jan2","2024-01-31","income","工资","","6.00",null);
        data.local("jan3","2024-01-31","income","退款","","0.32",null);
        data.local("first","2024-02-01","expense","其他","早餐","0.01","1735689600123");
        data.local("bus","2024-02-20","expense","交通","","0.75",null);
        data.local("pay","2024-02-20","income","工资","","8.00",null);
        data.local("extra","2024-02-24","income","餐饮","","0.12",null);
        data.local("return","2024-02-29","income","退费","","0.19",null);
        data.local("march","2024-03-01","expense","住宿","","2.00",null);
        data.local("dec","2024-12-31","expense","","","1.00",null);
        data.local("next","2025-01-01","income","工资","","9.00",null);
        Book book=new Book();
        book.add(data.lines);
        Book.Row dinner=new Book.Row(Book.hash("dinner"),Book.WX,
            Bills.parseTime("2024-02-29 23:59:59"),99,false,false,"晚餐","","餐饮","","",0);
        book.add(Collections.singleton(dinner));
        book.add(data.lines);
        byte[] before=book.encode();
        List<Book.Row> rows=book.visible();
        Book.Row pending=Book.notification(Book.ALIPAY,"支付宝","付款成功 3元","test",dinner.time*1000);
        Book.Row hidden=new Book.Row(Book.hash("hidden"),Book.ALI,dinner.time,900,false,false,"","","","","",0);
        hidden.hidden=true;
        rows.add(pending);
        rows.add(hidden);

        int[] classified={0};
        Stats month=Stats.calculate(rows,feb,false,r->{
            classified[0]++;
            return r.detail.equals("早餐")?"餐饮":r.category;
        });
        ok(month.count==6&&month.expense==175&&month.income==812&&month.refund==19&&month.balance()==656,
            "monthly gross expense, income, refunds and balance exclude hidden and pending rows");
        ok(month.previousCount==3&&month.previousExpense==101&&month.previousIncome==600&&month.previousRefund==32,
            "previous month stops at Shanghai midnight");
        ok(month.expenses.length==29&&month.expenses[0]==1&&month.expenses[19]==75&&month.expenses[28]==99
            &&month.incomes[19]==800&&month.incomes[23]==12&&month.refunds[28]==19,
            "leap day and date-only entries use ledger dates instead of creation times");
        Stats.Group top=month.expenseGroups.get(0);
        ok(month.expenseGroups.size()==2&&top.name.equals("餐饮")&&top.fen==100
            &&top.rows.equals(Arrays.asList(dinner,data.lines.get(4))),
            "category drill-down preserves original rows and visible order");
        ok(month.incomeGroups.size()==2&&month.incomeGroups.get(0).fen==800
            &&month.incomeGroups.get(1).name.equals("餐饮")&&month.incomeGroups.get(1).fen==12
            &&month.refundRows.equals(Collections.singletonList(data.lines.get(8))),
            "income and expenses with the same category stay separate from refunds");
        ok(classified[0]==5&&Arrays.equals(before,book.encode()),
            "classify each current non-refund row once without changing the ledger");

        Stats year=Stats.calculate(rows,feb,true,r->r.category);
        ok(year.count==11&&year.expense==576&&year.income==1412&&year.refund==51
            &&year.previousCount==1&&year.previousIncome==300&&year.previousExpense==0,
            "calendar-year comparison covers January through December only");
        ok(year.expenses.length==12&&year.expenses[0]==101&&year.expenses[1]==175&&year.expenses[2]==200
            &&year.expenses[11]==100&&year.incomes[1]==812&&year.refunds[0]==32&&year.refunds[1]==19,
            "yearly monthly buckets retain empty intervals");
        ok(year.topExpenses.equals(Arrays.asList(data.lines.get(9),data.lines.get(1),data.lines.get(10),
            dinner,data.lines.get(5)))&&year.topIncomes.equals(Arrays.asList(data.lines.get(6),data.lines.get(2),data.lines.get(7))),
            "largest five expenses and income rank independently and exclude refunds");
        List<Book.Row> ties=new ArrayList<>();
        for(int i=0;i<7;i++)ties.add(new Book.Row(Book.hash("equal"+i),Book.WX,dinner.time-i,
            i==6?101:100,false,false,"","","","","",0));
        Stats ordered=Stats.calculate(ties,feb,false,r->"餐饮");
        ok(ordered.topExpenses.equals(Arrays.asList(ties.get(6),ties.get(0),ties.get(1),ties.get(2),ties.get(3))),
            "ranking keeps newest rows at the cutoff for equal amounts");
        Stats jan=Stats.calculate(rows,YearMonth.of(2025,1),false,r->r.category);
        ok(jan.count==1&&jan.previousExpense==100&&jan.income==900&&jan.expenses.length==31,
            "January compares against the preceding December");
        Stats empty=Stats.calculate(Collections.emptyList(),YearMonth.of(2023,2),false,r->r.category);
        ok(empty.count==0&&empty.balance()==0&&empty.expenses.length==28
            &&empty.expenseGroups.isEmpty()&&empty.incomeGroups.isEmpty()&&empty.refundRows.isEmpty(),
            "empty non-leap month has no fabricated categories");
    }
}
