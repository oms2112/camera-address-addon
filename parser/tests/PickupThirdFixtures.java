package org.delivery.overlaytest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Scoped checks independent of the opt-in archived originals. */
public final class PickupThirdFixtures {
    private static int checks;
    private static final java.util.List<String> failures = new java.util.ArrayList<>();

    public static void main(String[] args) throws Exception {
        Path path = Path.of(args[0]);
        var rules = PickupRules.read(Files.readString(path.resolve("parser_rules.json")), Files.readString(path.resolve("address_rules.json")));
        capacityAndDisplay();
        flattenedCommon(rules);
        ownership(rules);
        if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
        System.out.println(checks + " third integration target checks passed");
    }

    private static void flattenedCommon(PickupRules rules) {
        String input = """
                보내는 사람 가상발송님
                010-0000-9100
                경기 시흥시 예시로 20

                공통 상품명 케이스 공통 화물가액 50000원 공통 운임 선불 4500원 공통 박스 수량 1박스 공통 박스 규격 5kg 110cm 이하

                가상수신 님
                010-0000-9101
                서울 중구 예시로 110
                102동 302호
                상품명 운동화
                2박스

                가상수하 님
                010-0000-9102
                서울 중구 예시로 120
                103동 403호
                3박스

                이상 2건입니다.
                """;
        var result = new BatchPickupParser(rules).parse(input,false);
        check(result.items().size()==2 && result.expectedCount()==2 && !result.boundaryReview(),"flattened explicit fields count");
        if(result.items().size()!=2)return;
        var batch=new PickupBatch();batch.add(result.items());
        result.items().get(0).edit("운임","4501");
        var a=result.items().get(0);
        var b=result.items().get(1);
        for(var e:Map.of("상품명","운동화","화물가액","50000","운임","4501","박스 수량","2","r상세주소","102동 302호").entrySet())
            check(batch.get(a,e.getKey()).equals(e.getValue()),"explicit first field "+e.getKey());
        for(var e:Map.of("상품명","케이스","화물가액","50000","운임","4500","박스 수량","3","r상세주소","103동 403호").entrySet())
            check(batch.get(b,e.getKey()).equals(e.getValue()),"scoped second field "+e.getKey());
        check(batch.prepaid(x->true).equals(new PickupBatch.Prepaid(2,5,"22502")),"edited fare settlement");
        b.selected=false;
        check(batch.prepaid(x->true).equals(new PickupBatch.Prepaid(1,2,"9002")),"selection settlement");
        b.selected=true;
        batch.remove(a);
        check(batch.prepaid(x->true).equals(new PickupBatch.Prepaid(1,3,"13500")),"deletion settlement");
        var bad=new BatchPickupParser(rules).parse(input.replace("공통 운임 선불 4500원","공통 운임 미정"),false);
        var badModel=new PickupBatch();badModel.add(bad.items());
        check(!bad.items().isEmpty() && bad.items().stream().allMatch(i -> badModel.issues(i).contains("운임")
                && badModel.get(i,"운임").isEmpty()),"invalid imported common fare cannot fall back");
    }

    private static void ownership(PickupRules rules) {
        var parser=new BatchPickupParser(rules);
        for(String sep:List.of("\n\n","\n")) {
            String input = "가상수신가 님\n서울 중구 예시로 101\n101동 201호\n0502-0000-9101"+sep
                    +"서울 중구 예시로 102\n102동 202호\n가상수신나 님\n0503-0000-9102"+sep
                    +"가상수신다 님\n0502-0000-913\n서울 중구 예시로 103\n103동 203호";
            var result=parser.parse(input,false);
            check(result.items().size()==3,"address-first including invalid 050 row count");
            if(result.items().size()!=3)continue;
            var batch=new PickupBatch();batch.add(result.items());
            var middle=result.items().get(1);var end=result.items().get(2);
            check(batch.get(middle,"r전화번호1").equals("050300009102"),"valid 050 belongs to preceding recipient");
            check(batch.get(end,"r전화번호1").isEmpty() && batch.issues(end).contains("수하인 전화번호1"),"invalid 050 stays unassigned");
            check(batch.get(end,"r상세주소").equals("103동 203호")&&!batch.issues(end).contains("수하인 상세주소"),
                    "phone issue never becomes a detail issue");
            check(middle.sourceRange!=null && end.sourceRange!=null && middle.sourceRange.end()<=end.sourceRange.start(),
                    "source ranges are disjoint");
        }
    }

    private static void capacityAndDisplay() {
        check(PickupFare.cardFare(PickupFare.amounts("4321","","1",PickupFare.SIZE,true),"1").equals("4,321원"),"single box display");
        check(PickupFare.cardFare(PickupFare.amounts("4500","","3",PickupFare.SIZE,true),"3").equals("4,500원 × 3 = 13,500원"),"multi box display");
        var stated=PickupFare.amounts("0","15000","3",PickupFare.SIZE,false);
        check(PickupFare.cardFare(stated,"3").equals("총 15,000원 (명시)") && stated.suppliedToForm().equals("15000"),
                "stated total displayed and passed unchanged");
        int[][] table={{1,4500},{2,4500},{3,4500},{2,5251},{4,4000},{1,4500},{2,5000},{1,4321},{1,8500},{1,7000},
                {3,5000},{1,4500},{2,5250},{1,6000},{3,4500},{1,4500},{2,5500},{1,4500},{1,6700},{2,4500}};
        var batch=new PickupBatch();
        var items=new java.util.ArrayList<PickupBatchItem>();
        for(int i=0;i<table.length;i++){
            var item=new PickupBatchItem();
            item.edit("s이름","가상발송인");item.edit("s전화번호1","01000009100");item.edit("s기본주소","경기 시흥시 예시로 20");
            item.edit("r이름","가상수신인");item.edit("r전화번호1","0100000"+(9200+i));item.edit("r기본주소","서울 중구 예시로 "+(110+i));
            item.edit("상품명","가상서류"); item.edit("박스 수량",Integer.toString(table[i][0]));item.edit("운임",Integer.toString(table[i][1]));
            if(i==3 || i==9 || i==13)item.edit("운임구분","착불");
            if(i==17)item.edit("박스 규격",PickupFare.SIZES[2]);
            items.add(item);
        }
        check(batch.add(items) && batch.selectedReady()==19,"one explicit minimum-fare rejection");
        check(batch.prepaid(x->true).equals(new PickupBatch.Prepaid(16,30,"145021")),"independent provided freight table");
    }

    private static void check(boolean valid,String label){ checks++;if(!valid)failures.add(label); }
}
