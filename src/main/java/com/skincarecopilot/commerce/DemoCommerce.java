package com.skincarecopilot.commerce;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.*;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 只计算和读取模拟报价，所有金额与履约状态均与真实产品事实分离。 */
@Service
public class DemoCommerce {
    public static final String NOTICE = "产品资料来自 Open Beauty Facts；商家、价格、库存、运费及税费为模拟数据，仅用于功能演示。";
    public static final String VERSION = "demo-v1";
    public record Offer(String offerId, String productId, String specificationKey, String seller, String warehouse,
            String region, BigDecimal price, BigDecimal discountRate, int stock, int simulatedWeightG, String currency, String version) { }
    public record Quote(String offerId, String productId, String specificationKey, String seller, int quantity, BigDecimal unitPrice, int stock, String warehouseId, String warehouseRegion,
            String destination, String status, BigDecimal subtotal, BigDecimal discount, BigDecimal shipping,
            BigDecimal tax, BigDecimal total, int simulatedLogisticsWeightG, String currency,
            String shippingRule, String taxBasis, String ruleVersion, boolean simulated) { }
    private final JdbcTemplate jdbc;
    private final CatalogStore catalog;
    public DemoCommerce(JdbcTemplate jdbc, CatalogStore catalog) { this.jdbc=jdbc; this.catalog=catalog; }
    public int generate() throws Exception {
        JsonNode cfg;
        try (var in = new ClassPathResource("demo-commerce.json").getInputStream()) { cfg=new ObjectMapper().readTree(in); }
        for (var warehouse : cfg.path("warehouses")) {
            String id=warehouse.path("id").asText(), region=warehouse.path("region").asText();
            insert("demo_warehouse", "warehouse_id", id, List.of(id,region,true,VERSION));
            for (var destination : cfg.path("destinations")) {
                String target=destination.asText(); var rules=cfg.path("shipping");
                boolean sameCity=region.equals("上海")&&target.equals("上海"), sameRegion=region.equals(target)||region.equals("上海")&&target.equals("华东");
                BigDecimal fee=rules.path(sameCity?"sameCityFee":sameRegion?"sameRegionFee":"crossRegionFee").decimalValue();
                String ruleId=VERSION+":"+id+":"+target;
                insert("demo_shipping_rule","rule_id",ruleId,List.of(ruleId,region,target,rules.path("firstWeightG").asInt(),fee,
                        rules.path("extraWeightG").asInt(),rules.path("extraFee").decimalValue(),rules.path("freeThreshold").decimalValue(),
                        rules.path("thresholdBasis").asText(),!target.equals("偏远"),true,VERSION));
            }
        }
        for (var destination : cfg.path("destinations")) {
            String region=destination.asText();
            insert("demo_tax_rule","region",region,List.of(region,new BigDecimal(cfg.path("tax").path(region).asText()),cfg.path("tax").path("basis").asText(),true,VERSION));
        }
        var products=jdbc.query("SELECT product_id,derived_category,specification_key FROM catalog_product ORDER BY product_id",
                (r,n)-> List.of(r.getString(1),r.getString(2),r.getString(3)));
        for (var p : products) {
            long hash=number(p.get(0)+"|"+cfg.path("seed").asLong());
            if (hash%17==0) continue;
            var range=cfg.path("priceRanges").path(p.get(1));
            if (!range.isArray()) range=cfg.path("priceRanges").path("其他护肤");
            int lo=range.get(0).asInt(), hi=range.get(1).asInt();
            for (int i=0;i<2+hash%2;i++) {
                long variant=number(p.get(0)+"|"+p.get(2)+"|"+i+"|"+cfg.path("seed").asLong());
                String offerId=VERSION+":"+p.get(0)+":"+p.get(2).substring(0,12)+":"+i;
                BigDecimal price=BigDecimal.valueOf(lo*100L+variant%((hi-lo)*100L+1),2);
                var warehouse=cfg.path("warehouses").get(i);
                insert("demo_offer","offer_id",offerId,List.of(offerId,p.get(0),p.get(2),"虚拟商家"+(i+1),warehouse.path("id").asText(),price,
                        new BigDecimal(i==0?"0.00":i==1?"0.05":"0.08"),"CNY",variant%7==0?0:(int)(10+variant%80),
                        (int)(100+variant%901),true,VERSION));
            }
        }
        return jdbc.queryForObject("SELECT COUNT(*) FROM demo_offer",Integer.class);
    }
    private void insert(String table,String key,String id,List<Object> values) {
        String placeholders=String.join(",",Collections.nCopies(values.size(),"?"));
        var args=new ArrayList<>(values); args.add(id);
        jdbc.update("INSERT INTO "+table+" SELECT "+placeholders+" WHERE NOT EXISTS (SELECT 1 FROM "+table+" WHERE "+key+"=?)",args.toArray());
    }
    private static long number(String text) { return new BigInteger(CatalogImporter.digest(text).substring(0,12),16).longValue(); }
    public List<Offer> offers(String productId) {
        return jdbc.query("SELECT o.*,w.region FROM demo_offer o JOIN demo_warehouse w ON w.warehouse_id=o.warehouse_id WHERE o.product_id=? AND o.simulated=TRUE AND o.generation_version=? ORDER BY o.offer_id",
                (r,n)->new Offer(r.getString("offer_id"),r.getString("product_id"),r.getString("specification_key"),r.getString("seller_name"),
                        r.getString("warehouse_id"),r.getString("region"),r.getBigDecimal("unit_price"),r.getBigDecimal("discount_rate"),r.getInt("stock"),
                        r.getInt("simulated_logistics_weight_g"),r.getString("currency"),r.getString("generation_version")),productId,VERSION);
    }
    public Quote calculate(String offerId,int quantity,String destination,BigDecimal budget,boolean landed) {
        if (quantity<1||quantity>99) throw new IllegalArgumentException("数量为1–99");
        if (!List.of("上海","华东","华北","华南","偏远").contains(destination)) throw new IllegalArgumentException("请选择模拟配送区域");
        if (budget!=null&&(budget.signum()<0||budget.compareTo(new BigDecimal("9999999.99"))>0)) throw new IllegalArgumentException("预算无效");
        var ids=jdbc.queryForList("SELECT product_id FROM demo_offer WHERE offer_id=? AND simulated=TRUE",String.class,offerId);
        if(ids.isEmpty())throw new IllegalArgumentException("报价不存在");
        Offer offer=offers(ids.get(0)).stream().filter(x->x.offerId().equals(offerId)).findFirst().orElseThrow();
        CatalogStore.Product product=catalog.find(offer.productId()).orElseThrow();
        String status="AVAILABLE";
        if(!product.specificationKey().equals(offer.specificationKey()))status="STALE_SPECIFICATION";
        else if(offer.stock()<quantity)status="OUT_OF_STOCK";
        if(offer.price().signum()<0||offer.price().compareTo(new BigDecimal("9999999"))>0||offer.discountRate().signum()<0
                ||offer.discountRate().compareTo(BigDecimal.ONE)>0||offer.simulatedWeightG()<1||offer.simulatedWeightG()>10000)throw new IllegalArgumentException("模拟报价数据越界");
        var rules=jdbc.queryForList("SELECT * FROM demo_shipping_rule WHERE from_region=? AND to_region=? AND generation_version=?",offer.region(),destination,VERSION);
        if(rules.size()!=1)throw new IllegalStateException("配送规则缺失或重复");
        var r=rules.get(0);
        if(!Boolean.TRUE.equals(r.get("DELIVERABLE"))&&status.equals("AVAILABLE"))status="UNDELIVERABLE";
        int first=((Number)r.get("FIRST_WEIGHT_G")).intValue(),step=((Number)r.get("EXTRA_WEIGHT_G")).intValue();
        if(first<1||step<1||first>100000||step>100000)throw new IllegalStateException("重量规则越界");
        for(String field:List.of("FIRST_FEE","EXTRA_FEE","FREE_THRESHOLD")) {
            BigDecimal value=(BigDecimal)r.get(field);
            if(value==null||value.signum()<0||value.compareTo(new BigDecimal("9999999.99"))>0)throw new IllegalStateException("金额规则越界");
        }
        if(!"DISCOUNTED_GOODS".equals(r.get("THRESHOLD_BASIS")))throw new IllegalStateException("未知包邮口径");
        BigDecimal subtotal=money(offer.price().multiply(BigDecimal.valueOf(quantity)));
        BigDecimal discount=money(subtotal.multiply(offer.discountRate()));
        BigDecimal goods=subtotal.subtract(discount);
        int weight=Math.multiplyExact(offer.simulatedWeightG(),quantity);
        int units=(Math.max(0,weight-first)+step-1)/step;
        BigDecimal shipping=goods.compareTo((BigDecimal)r.get("FREE_THRESHOLD"))>=0?money(BigDecimal.ZERO)
                :money(((BigDecimal)r.get("FIRST_FEE")).add(((BigDecimal)r.get("EXTRA_FEE")).multiply(BigDecimal.valueOf(units))));
        var taxes=jdbc.queryForList("SELECT * FROM demo_tax_rule WHERE region=? AND generation_version=?",destination,VERSION);
        if(taxes.size()!=1)throw new IllegalStateException("税费规则缺失");
        var t=taxes.get(0); BigDecimal rate=(BigDecimal)t.get("TAX_RATE");
        if(rate.signum()<0||rate.compareTo(BigDecimal.ONE)>0)throw new IllegalStateException("税率越界");
        String basis=(String)t.get("TAX_BASIS");
        BigDecimal taxable=switch(basis){case "DISCOUNTED_GOODS_PLUS_SHIPPING"->goods.add(shipping);case "DISCOUNTED_GOODS"->goods;default->throw new IllegalStateException("未知计税口径");};
        BigDecimal tax=money(taxable.multiply(rate)); BigDecimal total=money(goods.add(shipping).add(tax));
        if(total.signum()<0||total.compareTo(new BigDecimal("9999999.99"))>0)throw new IllegalArgumentException("最终金额越界");
        if(budget!=null&&(landed?total:goods).compareTo(budget)>0&&status.equals("AVAILABLE"))status="OVER_BUDGET";
        return new Quote(offerId,offer.productId(),offer.specificationKey(),offer.seller(),quantity,offer.price(),offer.stock(),offer.warehouse(),offer.region(),destination,status,subtotal,discount,shipping,tax,total,
                weight,"CNY",(String)r.get("RULE_ID"),basis,VERSION+":"+CatalogImporter.digest(offer.toString()+product.specificationKey()+new TreeMap<>(r)+new TreeMap<>(t)).substring(0,12),true);
    }
    private static BigDecimal money(BigDecimal value) { return value.setScale(2,RoundingMode.HALF_UP); }
}
