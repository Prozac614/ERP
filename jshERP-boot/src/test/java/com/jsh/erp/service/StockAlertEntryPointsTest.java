package com.jsh.erp.service;

import com.jsh.erp.config.PerformanceOptimizationConfig;
import com.jsh.erp.datasource.entities.Material;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Date;
import static org.mockito.Mockito.*;
import static org.junit.Assert.*;

public class StockAlertEntryPointsTest {
    @Test public void dailyTaskUsesEachTenantAndContinuesAfterOneFailure() {
        StockAlertSettingsService service=mock(StockAlertSettingsService.class);
        PerformanceOptimizationConfig task=new PerformanceOptimizationConfig();
        ReflectionTestUtils.setField(task,"stockAlertSettingsService",service);
        when(service.activeTenants()).thenReturn(Arrays.asList(133L,145L));
        when(service.recalculate(133L,true)).thenThrow(new IllegalStateException("tenant failure"));
        task.updateStockAlertStatusDaily();
        verify(service).recalculate(133L,true);
        verify(service).recalculate(145L,true);
    }
    @Test public void safetyStockFormulaIsUnchanged() {
        assertEquals(new BigDecimal("360"),new MaterialService().calculateLowSafeStock(new BigDecimal("2")));
    }
}
