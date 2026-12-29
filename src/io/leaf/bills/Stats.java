package io.leaf.bills;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;

/** Calendar totals in fen, using the same confirmed rows as the monthly ledger. */
final class Stats {
    long expense,income,refund;
    long previousExpense,previousIncome,previousRefund;
    int count,previousCount;
    final long[] expenses,incomes,refunds;
    final List<Group> expenseGroups=new ArrayList<>(),incomeGroups=new ArrayList<>();
    final List<Book.Row> refundRows=new ArrayList<>();
    final List<Book.Row> topExpenses=new ArrayList<>(5),topIncomes=new ArrayList<>(5);

    static final class Group {
        final String name;
        final List<Book.Row> rows=new ArrayList<>();
        long fen;

        Group(String name){this.name=name;}
    }

    private Stats(int periods){
        expenses=new long[periods];
        incomes=new long[periods];
        refunds=new long[periods];
    }

    long balance(){return income+refund-expense;}

    // Input is newest first. Preserve that order for equal amounts, including at the cutoff.
    private static void rank(List<Book.Row> top,Book.Row row){
        int i=0;
        while(i<top.size()&&top.get(i).fen>=row.fen)i++;
        if(i==5)return;
        if(top.size()==5)top.remove(4);
        top.add(i,row);
    }

    static Stats calculate(List<Book.Row> visible,YearMonth month,boolean yearly,Function<Book.Row,String> category){
        int periods=yearly?12:month.lengthOfMonth();
        Stats result=new Stats(periods);
        LocalDate first=(yearly?month.withMonth(1):month).atDay(1);
        LocalDate prior=yearly?first.minusYears(1):first.minusMonths(1);
        long previousStart=prior.atStartOfDay(Book.ZONE).toEpochSecond();
        // Calendar boundaries avoid converting thousands of row timestamps on every render.
        long[] starts=new long[periods+1];
        for(int i=0;i<=periods;i++){
            LocalDate date=yearly?first.plusMonths(i):first.plusDays(i);
            starts[i]=date.atStartOfDay(Book.ZONE).toEpochSecond();
        }

        Map<String,Group> spending=new HashMap<>(),earning=new HashMap<>();
        for(Book.Row row:visible){
            if(row.notice||row.hidden||row.time<previousStart||row.time>=starts[periods])continue;
            if(row.time<starts[0]){
                result.previousCount++;
                if(row.refund)result.previousRefund+=row.fen;
                else if(row.income)result.previousIncome+=row.fen;
                else result.previousExpense+=row.fen;
                continue;
            }

            result.count++;
            int index=Arrays.binarySearch(starts,row.time);
            if(index<0)index=-index-2; // start immediately before the insertion point
            if(row.refund){
                result.refund+=row.fen;
                result.refunds[index]+=row.fen;
                result.refundRows.add(row);
                continue;
            }
            if(row.income){
                rank(result.topIncomes,row);
                result.income+=row.fen;
                result.incomes[index]+=row.fen;
            }else{
                rank(result.topExpenses,row);
                result.expense+=row.fen;
                result.expenses[index]+=row.fen;
            }
            String name=category.apply(row);
            if(name==null||name.trim().isEmpty())name="其他";
            Group group=(row.income?earning:spending).computeIfAbsent(name,Group::new);
            group.fen+=row.fen;
            group.rows.add(row);
        }
        Comparator<Group> byAmount=Comparator.comparingLong((Group g)->g.fen).reversed().thenComparing(g->g.name);
        result.expenseGroups.addAll(spending.values());
        result.incomeGroups.addAll(earning.values());
        result.expenseGroups.sort(byAmount);
        result.incomeGroups.sort(byAmount);
        return result;
    }
}
