package org.delivery.overlaytest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Follow-up PC checks. All fixtures refer to synthetic contacts. */
public final class PickupFollowupFixtures {
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    private static PickupRules rules;
    private static BatchPickupParser parser;
    private static final String REC = "가상받는(가상별칭) 님\n010-0000-9001\n서울 중구 예시로 110";
    private static final String FROM = "보내는 사람: 가상발송\n010-0000-8000\n경기 시흥시 예시로 20";
    private static final String MARKS = "가나다라마바사아자차카타파하거너더러머버서";
    private static final int[][] ORDERS = {{0,1,2},{0,2,1},{1,0,2},{1,2,0},{2,0,1},{2,1,0}};

    public static void main(String[] args) throws Exception {
        Path at = Path.of(args[0]);
        rules = PickupRules.read(Files.readString(at.resolve("parser_rules.json")), Files.readString(at.resolve("address_rules.json")));
        parser = new BatchPickupParser(rules);
        boundaries(); chat(); addresses(); phones(); cargo(); settlement();
        if (!failures.isEmpty()) throw new AssertionError(failures.size() + "/" + checks + " follow-up check failures\n"
                + String.join("\n", failures.subList(0, Math.min(failures.size(), 65))));
        System.out.println(checks + " follow-up field, isolation, OCR and settlement checks passed");
    }

    private static void boundaries() {
        for (int n : new int[]{1,2,5,10,20,21}) for (int layout=0; layout<4; layout++) {
            var lines = new ArrayList<String>();
            for (int i=0; i<n; i++) {
                String mark = MARKS.substring(i, i+1);
                String s = "송하인: 가상발송" + mark + "\n010-0000-" + (8100+i) + "\n경기 시흥시 예시로 " + (20+i);
                String r = (layout == 3 && i % 3 == 0 ? "" : "수하인: ") + "가상수신" + mark + " 고객님"
                        + "\n010.0000." + (9100+i) + "\n서울 중구 예시로 " + (110+i);
                lines.add((layout == 1 || (layout == 2 && i % 2 == 1) ? r+"\n"+s : s+"\n"+r)
                        + "\n상품명 가상서류");
            }
            for (String separator : List.of("\n", "\n---\n")) {
                var result = parser.parse(String.join(separator, lines), false);
                check(result.items().size() == n && !result.boundaryReview(), "mixed order count " + n + "/" + layout + "/" + separator.length()
                        + " got " + result.items().size() + " " + result.errors());
                for (int i=0; i<Math.min(n,result.items().size()); i++) {
                    var item = result.items().get(i);
                    String mark = MARKS.substring(i,i+1);
                    local(item, Map.of("s이름","가상발송"+mark, "r이름","가상수신"+mark+" 고객님",
                            "s전화번호1","0100000"+(8100+i),"r전화번호1","0100000"+(9100+i),
                            "s기본주소","경기 시흥시 예시로 "+(20+i),"r기본주소","서울 중구 예시로 "+(110+i),
                            "상품명","가상서류"), "paired "+layout+"/"+i);
                }
            }
        }
        for (int i=0;i<ORDERS.length;i++) for (int commonIndex=0;commonIndex<3;commonIndex++) {
            String[] first={"가상수신가입니다.", "010-0000-9001","서울 중구 예시로 110"};
            String[] second={"가상수신나 님", "010-0000-9002","서울 중구 예시로 111"};
            int[] permutation=ORDERS[i];
            var rows=new ArrayList<>(List.of(ordered(first,permutation), ordered(second,permutation)));
            rows.add(commonIndex,"따로 적은 것 빼고 전부 겨울옷이고 총 2건입니다.\n"+FROM);
            var result=parser.parse(String.join("\n\n",rows),false);
            check(result.items().size()==2 && result.expectedCount()==2,"scope location "+i+"/"+commonIndex+" got "+result.items().size());
            if(result.items().size()!=2) continue;
            var model=new PickupBatch();
            model.add(result.items());
            for (var item: result.items()) {
                val(model.get(item,"상품명"),"겨울옷","scope product");
                val(model.get(item,"s이름"),"가상발송","scope sender");
            }
            local(result.items().get(0),Map.of("r이름","가상수신가","r전화번호1","01000009001"),"scope and name endings");
        }
        var result=parser.parse(FROM+"\n받는 사람: 가상받는가\n010-0000-9001\n서울 중구 예시로 110\n"
                + "수하인: 가상확인\n---\n"+FROM.replace("8000","8001")
                + "\n받는 사람: 가상받는나\n010-0000-9002\n서울 중구 예시로 111",false);
        check(result.boundaryReview() || result.items().stream().anyMatch(item->item.local("r이름").equals("가상확인")),"ambiguous input remains available");
        check(result.items().stream().anyMatch(item->item.local("r전화번호1").equals("01000009002")),"complete order after uncertain block retained");
    }

    private static void chat() {
        var text=new StringBuilder("[가상대화] [오전 9:01] 기사님 안녕하세요~ 오늘 20건 부탁드려요\n"
                + "--------------- 2025년 12월 13일 토요일 ---------------\n"
                + "[가상대화] [오전 9:02] "+FROM+"\n[가상대화] [오전 9:03] 전부 상품명 의류입니다.\n"
                + "[가상대화] [오전 9:04] 사진\n[가상대화] [오전 9:05] 이모티콘\n");
        for(int i=0;i<20;i++) text.append("[가상대화] [오전 9:06] [가상수신").append(MARKS.charAt(i)).append("]\n")
                .append("010-0000-").append(9001+i).append("\n서울 중구 예시로 ").append(110+i)
                .append("\n101동 ").append(201+i).append("호\n")
                .append(i==0?"상품명 휴대폰 케이스\n배송 전에 전화해주세요.\n":"");
        String original=text.toString();
        String normalized=PickupImportText.normalized(original);
        check(normalized.length()==original.length(),"Kakao UTF-16 positions preserved");
        check(normalized.indexOf("[가상수신가]")==original.indexOf("[가상수신가]"),"square-bracketed name is not chat metadata");
        var parsed=parser.parse(original,false);
        check(parsed.items().size()==20&&parsed.expectedCount()==20,
                "chat incl first contact, common fields and declared count got "+parsed.items().size()+"/"+parsed.expectedCount()+" "+parsed.errors());
        var batch=new PickupBatch(); batch.add(parsed.items());
        for(int i=0;i<Math.min(20,parsed.items().size());i++){
            var item=parsed.items().get(i);
            val(batch.get(item,"s이름"),"가상발송","chat inherited sender");
            val(batch.get(item,"상품명"),i==0?"휴대폰 케이스":"의류","chat common/local product");
            local(item,Map.of("r이름","가상수신"+MARKS.charAt(i),"r전화번호1","0100000"+(9001+i),
                    "r기본주소","서울 중구 예시로 "+(110+i),"r상세주소","101동 "+(201+i)+"호"),"chat contact"+i);
        }
        if(!parsed.items().isEmpty()) val(batch.get(parsed.items().get(0),"배송요청사항"),"배송 전 연락바랍니다.","chat first request");
    }

    private static void addresses() {
        check(PickupRegions.provinceCount()==17, "national offline index includes all 17 snapshot regions");
        var parcel=PickupAddress.parse("전북 전주시 완산구 동서학동 849-75");
        check(parcel!=null && PickupAddress.hasAlternateRoad(parcel,"만주부동산 (서학로 84)")
                && PickupAddress.merge(parcel,"전북 전주시 완산구 동서학동","849-75","만주부동산 (서학로 84)")==null,
                "alternative road must be verified independently before address merge");
        for (String[] test : new String[][]{
                {"청주시 흥덕구 예시로 10","충청북도"},{"전주시 완산구 예시로 10","전북특별자치도"},
                {"창원시 성산구 예시로 10","경상남도"},{"춘천시 예시로 10","강원특별자치도"},
                {"제주시 예시로 10","제주특별자치도"},{"홍성군 예시로 10","충청남도"},{"무안군 예시로 10","전라남도"},
                {"서울시 마포구 예시로 10","서울특별시"},{"부산시 연제구 예시로 10","부산광역시"},{"인천시 연수구 예시로 10","인천광역시"},
                {"대전시 서구 예시로 10","대전광역시"},{"광주시 서구 예시로 10","광주광역시"},{"울산시 남구 예시로 10","울산광역시"},
                {"강원도 춘천시 예시로 10","강원특별자치도"},{"전라북도 전주시 완산구 예시로 10","전북특별자치도"}}) {
            var key=PickupAddress.parse(test[0]);
            check(key!=null&&key.province().equals(test[1]),"qualified Korean locality "+test[0]+" got "+key);
        }
        for(String input:List.of("고성군 예시로 1","경기 청주시 예시로 1","대전 연제구 예시로 1")) {
            var key=PickupAddress.parse(input);
            check(key==null||key.province().isEmpty(),"do not force ambiguous/contradictory jurisdiction "+input);
        }
        parity("서울특별시 /\n마포구 /\n월드컵로 212 /\n본관 2층 안내실\n가상수신 님\n010-0000-9010",
                Map.of("r이름","가상수신 님","r기본주소","서울 마포구 월드컵로 212","r상세주소","본관 2층 안내실","r전화번호1","01000009010"));
        parity("가상수신 님\n010-0000-9010\n경기 수원시 팔달구\n효원로 241\n별관 지하1층 사무실",
                Map.of("r이름","가상수신 님","r기본주소","경기 수원시 팔달구 효원로 241","r상세주소","별관 지하1층 사무실"));
        for(String lot:List.of("산 1","산1번지"))
            parity("가상수신 님\n010-0000-9010\n경기도 시흥시 월곶동 "+lot,Map.of("r기본주소","경기 시흥시 월곶동 산 1"));
        parity("가상수신 님\n010-0000-9010\n전북 전주시 완산구 동서학동 849-75 만주부동산 (서학로 84)",
                Map.of("r기본주소","전북 전주시 완산구 동서학동 849-75","r상세주소","만주부동산 (서학로 84)"));
    }

    private static void phones() {
        for (var tel : List.of("0501-0000-9002","0502.0000.9002","0503 0000 9002","050400009002",
                "0505-0000-9002","0506-0000-9002","0507-0000-9002","0508-0000-9002")) {
            parity("가상수신 님\n부산 연제구 예시로 110\n"+tel+"\n114동 1514호",
                    Map.of("r이름","가상수신 님","r전화번호1",tel.replaceAll("[^0-9]",""),"r상세주소","114동 1514호"));
        }
        for (var tel:List.of("0500-0000-9002","0509-0000-9002","0501-00-9002"))
            val(PickupText.normalizedPhone(tel),"","unrecognized format remains invalid");
        parity("가상수신 님\n연락처 010-0000-1114\n보조 연락처 051-000-1114\n부산 연제구 예시로 110\n114동 1514호",
                Map.of("r이름","가상수신 님","r전화번호1","01000001114","r전화번호2","0510001114","r상세주소","114동 1514호"));
        for (String phone:List.of("０１０－００００－１３０７","010－0000－1307","010-0000-\n1307","010\n0000\n1307")) {
            String body="가상수신（가상별칭）님\n"+phone+"\n서울 중구 예시로 110\n116동 ０２０１호\n상품명 가상서류\n운임：４５００원";
            parity(body,Map.of("r이름","가상수신(가상별칭)님","r전화번호1","01000001307","r상세주소","116동 0201호","운임","4500"));
            check(PickupImportText.normalized(body).length()==body.length(), "OCR UTF-16 locations");
        }
        var mixed = new StringBuilder(FROM + "\n전부 상품명 가상서류입니다.\n");
        for (int i=0;i<20;i++) {
            String last = Integer.toString(1301+i);
            String tel = switch (i % 4) {
                case 0 -> "010-0000-\n"+last;
                case 1 -> "010\n0000\n"+last;
                case 2 -> "０１０－００００－"+last;
                default -> "010.0000."+last;
            };
            mixed.append("가상수신").append(MARKS.charAt(i)).append(" 님\n").append(tel)
                    .append("\n서울 중구 예시로 ").append(110+i).append("\n１１１동 ０２０１호\n");
        }
        var real = parser.parse(mixed.toString(),false);
        check(real.items().size()==20 && !real.boundaryReview(),"OCR phone wrapping does not cause cascading dropped contacts");
        var model = new PickupBatch();
        model.add(real.items());
        for (int i=0;i<Math.min(20,real.items().size());i++) {
            var row=real.items().get(i);
            local(row,Map.of("r이름","가상수신"+MARKS.charAt(i)+" 님","r전화번호1","0100000"+(1301+i),
                    "r기본주소","서울 중구 예시로 "+(110+i),"r상세주소","111동 0201호"),"wrapped OCR contact "+i);
            check(model.issues(row).isEmpty(),"exact normalized OCR remained ready "+i+model.issues(row));
        }
        String odd="가상수신 님\nO1O-OOOO-132O\n서울 중구 예시로 110\n101동 201호";
        var single=PickupText.parse(odd,rules);
        var multi=parser.parse(odd,false);
        val(single.fields().get("r전화번호1"),"01000001320","OCR observed ambiguous correction");
        check(single.spans().stream().anyMatch(span -> span.field().equals("r전화번호1")
                && odd.substring(span.start(),span.end()).equals("O1O-OOOO-132O")),"OCR phone candidate retains original span");
        check(single.uncertain().contains("r전화번호1"),"OCR digit-repair requires confirmation");
        check(multi.items().size()==1 && multi.items().get(0).uncertain("r전화번호1"),"batch OCR correction requires confirmation");
        var invalid=PickupText.parse(REC+"\n114동 1514호\n전화번호2: 0500-0000-9002",rules);
        check(invalid.uncertain().contains("r전화번호2")&&!invalid.uncertain().contains("r상세주소"),"optional phone impact isolated from detail "+invalid.uncertain());
        val(invalid.fields().get("r상세주소"),"114동 1514호","valid detail retained");
    }

    private static void cargo() {
        List<Map.Entry<String,Map<String,String>>> rows=List.of(
                Map.entry("운동화이고 물건 가격은 8만원입니다.",Map.of("상품명","운동화","화물가액","80000")),
                Map.entry("화장품 3개 들어있어요. 택배비는 선불 4500원입니다.",Map.of("상품명","화장품 3개","운임","4500","운임구분","선불")),
                Map.entry("생활용품 보내고 착불로 5250원 부탁드려요.",Map.of("상품명","생활용품","운임","5250","운임구분","착불")),
                Map.entry("책 5권입니다. 물품가액 3만5천원",Map.of("상품명","책 5권","화물가액","35000")),
                Map.entry("작업용 장갑 10켤레 보내주세요.",Map.of("상품명","작업용 장갑 10켤레")),
                Map.entry("강화유리 필름 3매입니다.",Map.of("상품명","강화유리 필름 3매")),
                Map.entry("쌀 20kg 보내요.",Map.of("상품명","쌀 20kg","화물중량","20")),
                Map.entry("절임배추 10kg입니다.",Map.of("상품명","절임배추 10kg","화물중량","10")),
                Map.entry("신선식품으로 접수해주세요.",Map.of("신선식품","예")),
                Map.entry("신선식품 켜주시고 선불 6000원 부탁드려요.",Map.of("신선식품","예","운임","6000","운임구분","선불")),
                Map.entry("특화 배송으로 부탁드립니다.",Map.of("배송 유형","특화")),
                Map.entry("USB-C 충전기 65W 보내요.",Map.of("상품명","USB-C 충전기 65W")),
                Map.entry("생활용품 보내요.",Map.of("상품명","생활용품")),
                Map.entry("전기장판입니다.",Map.of("상품명","전기장판")),
                Map.entry("운임은 따로 적지 않았습니다.",Map.of()),
                Map.entry("선불: ４５００원\n화물가액：５０，０００원",Map.of("운임구분","선불","운임","4500","화물가액","50000")));
        for(var row:rows){
            var fields=new java.util.HashMap<>(row.getValue());fields.put("r이름","가상받는(가상별칭) 님");
            parity(REC+"\n"+row.getKey(),fields);
            var parsed=parser.parse(REC+"\n"+row.getKey(),false);
            check(!parsed.boundaryReview(),"cargo does not create boundary "+row.getKey());
        }
        for (String label:List.of("공통 상품명","공통 품목명","공통 물품명")){
            var list=parser.parse(FROM+"\n"+label+" 휴대폰 케이스\n\n"+REC+"\n\n"
                    +REC.replace("받는","다음").replace("9001","9002").replace("110","111"),false);
            check(list.items().size()==2,"compound label count "+label);
            var batch=new PickupBatch();batch.add(list.items());
            for(var item:list.items()) val(batch.get(item,"상품명"),"휴대폰 케이스","compound label "+label);
        }
        var unknown=PickupText.parse(REC+"\n운임은 협의 중입니다.",rules);
        check(unknown.uncertain().contains("운임"),"unknown explicit fare is review, not fallback");
        var omitted=PickupText.parse(REC+"\n운임은 따로 적지 않았습니다.",rules);
        check(!omitted.fields().containsKey("운임")&&!omitted.uncertain().contains("운임"),"explicit omission is not an invalid value");
        for(String qty:List.of("0","-2")) {
            parity(REC+"\n박스 수량 "+qty+"박스",Map.of("박스 수량",qty));
            val(PickupFare.quantityIssue(qty),"박스 수량은 1박스 이상이어야 합니다.","quantity error "+qty);
        }
    }

    private static void settlement() {
        var result=parser.parse(FROM+"\n받는 사람: 가상받는가\n010-0000-9001\n서울 중구 예시로 110\n상품명 서류\n박스 수량 3\n선불 4500원",false);
        check(result.items().size()==1,"eligible settlement fixture");
        if(result.items().isEmpty()) return;
        var item=result.items().get(0); var batch=new PickupBatch();batch.add(result.items());
        check(batch.issues(item).isEmpty(),"no detail needed for qualified address "+batch.issues(item));
        val(batch.fares(item).suppliedToForm(),"4500","legacy order input never recomputes");
        check(batch.prepaid(x->true).equals(new PickupBatch.Prepaid(1,3,"13500")),"4500 x 3");
        item.selected=false;check(batch.prepaid(x->true).equals(new PickupBatch.Prepaid(0,0,"0")),"excluded deselected");
        item.selected=true;check(batch.prepaid(x->false).equals(new PickupBatch.Prepaid(0,0,"0")),"excluded by workflow gate");
        item.edit("운임구분","착불");check(batch.prepaid(x->true).equals(new PickupBatch.Prepaid(0,0,"0")),"excluded COD");
        item.edit("운임구분","선불"); item.edit("박스 수량","0");
        check(batch.issues(item).contains("박스 수량")&&batch.prepaid(x->true).orders()==0,"zero blocked");
        item.edit("박스 수량","2"); check(batch.prepaid(x->true).equals(new PickupBatch.Prepaid(1,2,"9000")),"quantity changes settlement");
        item.edit("운임","4321"); check(batch.prepaid(x->true).equals(new PickupBatch.Prepaid(1,2,"8642")),"exact one-won edits settle");
        item.edit("박스 수량","3"); item.edit("박스 규격","25kg 160cm 이하");
        check(batch.issues(item).contains("운임"),"minimum per box blocks");
        var both=PickupFare.amounts("4500","13500","3",PickupFare.SIZE,true);
        val(both.total(),"13500","reported total not multiplied");
        check(PickupFare.amounts("4500","14000","3",PickupFare.SIZE,true).issue()!=null,"conflicting claimed total");
        var effective=PickupFare.amounts("4000","13500","3",PickupFare.SIZE,false);
        check(effective.issue()==null && effective.perBox().isEmpty() && effective.total().equals("13500")
                && effective.suppliedToForm().equals("13500"),"total-only value not interpreted as per-box");
        parity(REC+"\n박스 수량 3\n총 운임 13500원",Map.of(PickupFare.TOTAL,"13500","박스 수량","3"));
    }

    private static void parity(String body, Map<String,String> expected) {
        var single=PickupText.parse(body,rules);
        var result=parser.parse(body,false);
        check(result.items().size()==1,"one batch contact: "+body.replace('\n','/')+" got "+result.items().size()+" "+result.errors());
        expected.forEach((key,value)->val(single.fields().get(key),value,"single "+key+" "+body.replace('\n','/')));
        if(result.items().size()==1) local(result.items().get(0),expected,"batch "+body.replace('\n','/'));
    }
    private static String ordered(String[] fields,int[] permutation){
        return String.join("\n",fields[permutation[0]],fields[permutation[1]],fields[permutation[2]]);
    }
    private static void local(PickupBatchItem item, Map<String,String> expected,String label){
        expected.forEach((key,value)->val(item.local(key),value,label+" "+key));
    }
    private static void val(Object actual,Object expected,String label){
        check(java.util.Objects.equals(actual,expected),label+" expected ["+expected+"] got ["+actual+"]");
    }
    private static void check(boolean ok,String label){checks++;if(!ok)failures.add(label);}
}
