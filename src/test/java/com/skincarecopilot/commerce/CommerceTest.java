package com.skincarecopilot.commerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.junit.jupiter.api.Assertions.*;

class CommerceTest {
    @TempDir Path dir;
    JdbcTemplate jdbc; CatalogStore store; DemoCommerce commerce; CatalogImporter importer;
    @BeforeEach void setup() {
        var ds=new DriverManagerDataSource("jdbc:h2:mem:c"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa","");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);
        jdbc=new JdbcTemplate(ds);store=new CatalogStore(jdbc);commerce=new DemoCommerce(jdbc,store);importer=new CatalogImporter(jdbc,new ObjectMapper());
    }
    Path sample(String extra) throws Exception {
        var p=dir.resolve("test.csv.gz");
        String header="code\tproduct_name\tbrands_en\tcategories_tags\tquantity\tingredients_text\tlast_modified_datetime\tcountries_tags\n";
        String rows="9900000000001\t测试保湿面霜\t测试品牌\ten:facial-creams\t30ml\tWater, Glycerin\t2026-01-01\ten:france\n"
                +"9900000000002\t测试保湿精华\t测试品牌\ten:serums,en:skin-care\t30ml\tWater, Parfum\t2026-01-01\ten:france\n";
        try(var out=new GZIPOutputStream(Files.newOutputStream(p))){out.write((header+rows+extra).getBytes(java.nio.charset.StandardCharsets.UTF_8));}return p;
    }
    @Test void importsIdempotentlyAndKeepsRawFactsAndUnknownIngredients() throws Exception {
        Path file=sample("9900000000001\t重复条码\t测试\ten:facial-creams\t50ml\tWater\t2026-01-01\t\n"
                +"9900000000003\t\t测试\ten:facial-creams\t30ml\tWater\t2026-01-01\t\n"
                +"9900000000004\t无成分\t测试\ten:facial-creams\t30ml\t\t2026-01-01\t\n"
                +"9900000000005\t洗发水\t测试\ten:shampoos\t30ml\tWater\t2026-01-01\t\n"
                +"9900000000006\t异常成分测试\t测试\ten:facial-creams\t30ml\t"+"X".repeat(6100)+"\t2026-01-01\t\n");
        var report=importer.load(file,250);var again=importer.load(file,250);
        assertEquals(3,report.selected());assertEquals(1,report.duplicate());assertEquals(1,report.missingName());
        assertEquals(1,report.missingIngredients());assertEquals(1,report.unrelatedCategory());assertEquals(1,report.parseExceptions());
        assertEquals(3,store.count());assertEquals(report.totalInDatabase(),again.totalInDatabase());
        var malformed=store.find("obf:9900000000006").orElseThrow();assertEquals(6100,malformed.ingredientsRaw().length());
        assertEquals("PARSE_UNKNOWN",malformed.quality());assertNull(malformed.version());
        assertEquals("UNPARSED",jdbc.queryForObject("SELECT parse_status FROM catalog_ingredient WHERE product_id=?",String.class,malformed.id()));
        assertEquals("FRAGRANCE",jdbc.queryForObject("SELECT normalized_name FROM catalog_ingredient WHERE product_id=? AND position=2",String.class,"obf:9900000000002"));
    }
    @Test void faceRecommendationDoesNotConfuseBodyEyeOrMedicinalProducts() throws Exception {
        importer.load(sample("9900000000003\t测试 Body Cream\t测试\ten:body-creams\t30ml\tWater\t2026-01-01\t\n"
                +"9900000000004\t测试 Eye Cream\t测试\ten:facial-creams\t30ml\tWater\t2026-01-01\t\n"
                +"9900000000005\tTolnaftate Cream\t测试\ten:facial-creams\t30ml\tWater\t2026-01-01\t\n"),250);
        assertEquals(List.of("obf:9900000000001"),store.search("保湿", "面霜",10).stream().map(CatalogStore.Product::id).toList());
        assertEquals(5,store.count(),"保留原始资料，推荐时核对使用部位");
    }
    @Test void generatorIsStableAndDoesNotOverwriteExistingOffer() throws Exception {
        importer.load(sample(""),250);int count=commerce.generate();assertTrue(count>=2);
        var before=jdbc.queryForList("SELECT * FROM demo_offer ORDER BY offer_id");
        assertEquals(count,commerce.generate());assertEquals(before,jdbc.queryForList("SELECT * FROM demo_offer ORDER BY offer_id"));
        String id=jdbc.queryForObject("SELECT MIN(offer_id) FROM demo_offer",String.class);
        jdbc.update("UPDATE demo_offer SET stock=123 WHERE offer_id=?",id);commerce.generate();
        assertEquals(123,jdbc.queryForObject("SELECT stock FROM demo_offer WHERE offer_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM demo_offer WHERE simulated=FALSE",Integer.class));
    }
    DemoCommerce.Offer fixedOffer() throws Exception {
        importer.load(sample(""),250);commerce.generate();
        var offers=commerce.offers("obf:9900000000001");assertFalse(offers.isEmpty());var offer=offers.get(0);
        jdbc.update("UPDATE demo_offer SET unit_price=100,discount_rate=0,stock=10,simulated_logistics_weight_g=500 WHERE offer_id=?",offer.offerId());
        jdbc.update("UPDATE demo_shipping_rule SET first_weight_g=500,extra_weight_g=500,first_fee=5,extra_fee=2,free_threshold=200,deliverable=TRUE WHERE from_region=? AND to_region='华东'",offer.region());
        jdbc.update("UPDATE demo_tax_rule SET tax_rate=.015,tax_basis='DISCOUNTED_GOODS_PLUS_SHIPPING' WHERE region='华东'");return offer;
    }
    @Test void freeShippingWeightTaxAndLandedBudgetBoundaries() throws Exception {
        var offer=fixedOffer();
        var q=commerce.calculate(offer.offerId(),1,"华东",new BigDecimal("106.58"),true);
        assertEquals(new BigDecimal("5.00"),q.shipping());assertEquals(new BigDecimal("1.58"),q.tax());assertEquals(new BigDecimal("106.58"),q.total());
        assertEquals("AVAILABLE",q.status());assertEquals("OVER_BUDGET",commerce.calculate(offer.offerId(),1,"华东",new BigDecimal("106.57"),true).status());
        assertEquals("AVAILABLE",commerce.calculate(offer.offerId(),1,"华东",new BigDecimal("100"),false).status());
        jdbc.update("UPDATE demo_offer SET simulated_logistics_weight_g=501 WHERE offer_id=?",offer.offerId());
        assertEquals(new BigDecimal("7.00"),commerce.calculate(offer.offerId(),1,"华东",null,true).shipping());
        assertEquals(new BigDecimal("0.00"),commerce.calculate(offer.offerId(),2,"华东",null,true).shipping());
        jdbc.update("UPDATE demo_offer SET unit_price=199.99,simulated_logistics_weight_g=500 WHERE offer_id=?",offer.offerId());
        assertEquals(new BigDecimal("5.00"),commerce.calculate(offer.offerId(),1,"华东",null,true).shipping());
        assertEquals(commerce.calculate(offer.offerId(),1,"华东",null,true),commerce.calculate(offer.offerId(),1,"华东",null,true));
    }
    @Test void freeThresholdUsesDiscountedGoodsAndTaxBasisIsExplicit() throws Exception {
        var offer=fixedOffer();
        jdbc.update("UPDATE demo_offer SET unit_price=210,discount_rate=.05 WHERE offer_id=?",offer.offerId());
        var quote=commerce.calculate(offer.offerId(),1,"华东",null,true);
        assertEquals(new BigDecimal("10.50"),quote.discount());
        assertEquals(new BigDecimal("5.00"),quote.shipping(),"优惠后199.50未达到200包邮阈值");
        jdbc.update("UPDATE demo_tax_rule SET tax_basis='DISCOUNTED_GOODS' WHERE region='华东'");
        var next=commerce.calculate(offer.offerId(),1,"华东",null,true);
        assertEquals(new BigDecimal("2.99"),next.tax());
        assertNotEquals(quote.ruleVersion(),next.ruleVersion());
        jdbc.update("UPDATE demo_shipping_rule SET first_fee=-1 WHERE from_region=? AND to_region='华东'",offer.region());
        assertThrows(IllegalStateException.class,()->commerce.calculate(offer.offerId(),1,"华东",null,true));
    }
    @Test void rejectsStockDeliveryStaleSpecificationAndInvalidInputs() throws Exception {
        var offer=fixedOffer();
        assertEquals("UNDELIVERABLE",commerce.calculate(offer.offerId(),1,"偏远",null,true).status());
        jdbc.update("UPDATE demo_offer SET stock=0 WHERE offer_id=?",offer.offerId());
        assertEquals("OUT_OF_STOCK",commerce.calculate(offer.offerId(),1,"华东",null,true).status());
        jdbc.update("UPDATE catalog_product SET specification_key='changed' WHERE product_id=?",offer.productId());
        assertEquals("STALE_SPECIFICATION",commerce.calculate(offer.offerId(),1,"华东",null,true).status());
        assertThrows(IllegalArgumentException.class,()->commerce.calculate(offer.offerId(),0,"华东",null,true));
        assertThrows(IllegalArgumentException.class,()->commerce.calculate(offer.offerId(),1,"未知地址",null,true));
    }
}
