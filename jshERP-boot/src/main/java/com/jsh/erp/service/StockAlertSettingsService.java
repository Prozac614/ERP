package com.jsh.erp.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import javax.annotation.Resource;
import java.util.*;
import java.math.BigDecimal;

/** Company-wide alert policy. All writes use an explicit tenant and serialize on its policy row. */
@Service
public class StockAlertSettingsService {
    @Resource private JdbcTemplate jdbc;

    public static void validateMonths(Integer months) {
        if (months == null || months < 1 || months > 24) {
            throw new IllegalArgumentException("预警周期必须为1至24个月的整数");
        }
    }

    private void requireTenant(Long tenantId) {
        if (tenantId == null || tenantId <= 0) throw new IllegalArgumentException("必须指定有效公司");
    }

    public Map<String, Object> get(Long tenantId) {
        requireTenant(tenantId);
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT months, version, updated_at AS updatedAt FROM jsh_stock_alert_config WHERE tenant_id=?", tenantId);
        if (!rows.isEmpty()) return rows.get(0);
        Map<String, Object> result = new HashMap<>();
        result.put("months", 6); result.put("version", 0);
        return result;
    }

    private Map<String, Object> lock(Long tenantId) {
        requireTenant(tenantId);
        jdbc.update("INSERT IGNORE INTO jsh_stock_alert_config(tenant_id,months,version) VALUES (?,6,0)", tenantId);
        return jdbc.queryForMap("SELECT months,version,updated_at FROM jsh_stock_alert_config WHERE tenant_id=? FOR UPDATE", tenantId);
    }

    @Transactional(value="transactionManager", rollbackFor=Exception.class)
    public Map<String, Object> save(Long tenantId, Long userId, Integer months, Long version) {
        validateMonths(months);
        Map<String, Object> previous = lock(tenantId);
        long currentVersion = ((Number) previous.get("version")).longValue();
        if (version == null || currentVersion != version) {
            throw new IllegalStateException("设置已被修改，请刷新后重试");
        }
        if (((Number)previous.get("months")).intValue() == months) {
            Map<String,Object> unchanged = get(tenantId);
            unchanged.put("message", "周期未变化，无需重算");
            return unchanged;
        }
        Date updatedAt = (Date) previous.get("updated_at");
        if (updatedAt != null && System.currentTimeMillis() - updatedAt.getTime() < 60000) {
            throw new IllegalStateException("周期修改过于频繁，请间隔60秒后重试");
        }
        jdbc.update("UPDATE jsh_stock_alert_config SET months=?,version=version+1,updated_by=?,updated_at=NOW() WHERE tenant_id=?",
            months, userId, tenantId);
        Map<String, Object> result = calculate(tenantId, null, months, true);
        jdbc.update("INSERT INTO jsh_stock_alert_config_history(tenant_id,old_months,new_months,updated_by,created_at) VALUES (?,?,?,?,NOW())",
            tenantId, previous.get("months"), months, userId);
        result.putAll(get(tenantId));
        return result;
    }

    @Transactional(value="transactionManager", rollbackFor=Exception.class)
    public Map<String, Object> recalculate(Long tenantId, boolean preserveIgnored) {
        Map<String, Object> config = lock(tenantId);
        return calculate(tenantId, null, ((Number) config.get("months")).intValue(), preserveIgnored);
    }

    public List<Long> activeTenants() {
        return jdbc.queryForList("SELECT DISTINCT tenant_id FROM jsh_material WHERE tenant_id>0 AND IFNULL(delete_flag,'0')<>'1'", Long.class);
    }

    private Map<String, Object> calculate(Long tenantId, Long materialId, int months, boolean preserveIgnored) {
        // Lock affected products before reading quantities; concurrent ignore actions cannot be overwritten accidentally.
        List<Object> args = new ArrayList<>(); args.add(tenantId);
        String materialFilter = materialId == null ? "" : " AND id=?";
        if (materialId != null) args.add(materialId);
        List<Map<String, Object>> materials = jdbc.queryForList(
            "SELECT id,stock_alert_status FROM jsh_material WHERE tenant_id=? AND IFNULL(delete_flag,'0')<>'1'" + materialFilter + " ORDER BY id FOR UPDATE", args.toArray());
        String itemFilter = materialId == null ? "" : " AND di.material_id=?";
        List<Object> salesArgs = new ArrayList<>(); salesArgs.add(tenantId); salesArgs.add(tenantId); salesArgs.add(months);
        if (materialId != null) salesArgs.add(materialId);
        List<Map<String, Object>> sales = jdbc.queryForList(
            "SELECT di.material_id, SUM(di.basic_number) AS qty FROM jsh_depot_item di JOIN jsh_depot_head dh ON dh.id=di.header_id " +
            "WHERE dh.tenant_id=? AND di.tenant_id=? AND dh.type='出库' AND dh.sub_type='销售' AND dh.status='1' " +
            "AND IFNULL(di.delete_flag,'0')<>'1' AND IFNULL(dh.delete_flag,'0')<>'1' " +
            "AND dh.oper_time>=DATE_SUB(CURDATE(),INTERVAL ? MONTH)" + itemFilter + " GROUP BY di.material_id", salesArgs.toArray());
        Map<Long, BigDecimal> quantities = new HashMap<>();
        for (Map<String, Object> row : sales) quantities.put(((Number)row.get("material_id")).longValue(), decimal(row.get("qty")));
        List<Object> stockArgs = new ArrayList<>(); stockArgs.add(tenantId);
        if (materialId != null) stockArgs.add(materialId);
        List<Map<String, Object>> stocks = jdbc.queryForList(
            "SELECT material_id,SUM(current_number) AS qty FROM jsh_material_current_stock WHERE tenant_id=? AND IFNULL(delete_flag,'0')<>'1'" +
            (materialId == null ? "" : " AND material_id=?") + " GROUP BY material_id", stockArgs.toArray());
        Map<Long, BigDecimal> inventory = new HashMap<>();
        for (Map<String, Object> row : stocks) inventory.put(((Number)row.get("material_id")).longValue(), decimal(row.get("qty")));
        int updated=0, ignored=0, alert=0, normal=0;
        List<Object[]> resultUpdates = new ArrayList<>();
        List<Object[]> ignoredUpdates = new ArrayList<>();
        for (Map<String, Object> row : materials) {
            Long id = ((Number)row.get("id")).longValue();
            BigDecimal sold = quantities.getOrDefault(id, BigDecimal.ZERO);
            boolean risk = inventory.getOrDefault(id, BigDecimal.ZERO).compareTo(sold)<0;
            if (preserveIgnored && "RISK_IGNORED".equals(row.get("stock_alert_status")) && (materialId == null || risk)) {
                ignoredUpdates.add(new Object[]{sold,id,tenantId});
                ignored++; continue;
            }
            resultUpdates.add(new Object[]{risk ? "STOCK_ALERT" : "NO_RISK", sold, id, tenantId});
            updated++; if(risk) alert++; else normal++;
        }
        if (!resultUpdates.isEmpty()) jdbc.batchUpdate("UPDATE jsh_material SET stock_alert_status=?,last_six_months_sales=?,stock_alert_updated_at=NOW() WHERE id=? AND tenant_id=?",resultUpdates);
        if (!ignoredUpdates.isEmpty()) jdbc.batchUpdate("UPDATE jsh_material SET last_six_months_sales=?,stock_alert_updated_at=NOW() WHERE id=? AND tenant_id=?",ignoredUpdates);
        Map<String,Object> result = new HashMap<>();
        result.put("success",true); result.put("totalCount",materials.size()); result.put("updatedCount",updated);
        result.put("ignoredCount",ignored); result.put("alertCount",alert); result.put("noRiskCount",normal);
        result.put("months",months);
        result.put("message",String.format("按%d个月校验完成：无风险%d个，告急%d个，保留已忽略%d个", months,normal,alert,ignored));
        return result;
    }

    private BigDecimal decimal(Object value) { return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString()); }
}
