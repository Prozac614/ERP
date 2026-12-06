package com.jsh.erp.utils;

import com.jsh.erp.datasource.entities.Function;
import com.jsh.erp.datasource.entities.User;
import com.jsh.erp.datasource.entities.UserBusiness;
import com.jsh.erp.service.FunctionService;
import com.jsh.erp.service.UserBusinessService;
import com.jsh.erp.service.UserService;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;
import javax.servlet.http.HttpServletRequest;
import java.util.Collections;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class StockAlertSettingsPermissionUtilTest {
    @Test public void sharedRoleIsResolvedWithoutTenantFiltering() throws Exception {
        UserService users=mock(UserService.class);
        UserBusinessService bindings=mock(UserBusinessService.class);
        FunctionService functions=mock(FunctionService.class);
        HttpServletRequest request=mock(HttpServletRequest.class);
        StockAlertSettingsPermissionUtil util=new StockAlertSettingsPermissionUtil();
        ReflectionTestUtils.setField(util,"userService",users);
        ReflectionTestUtils.setField(util,"userBusinessService",bindings);
        ReflectionTestUtils.setField(util,"functionService",functions);
        util.init();
        User owner=new User(); owner.setId(133L);owner.setTenantId(133L);
        when(users.getUserId(request)).thenReturn(133L);
        when(users.getUser(133L)).thenReturn(owner);
        UserBusiness role=new UserBusiness();role.setValue("[10]");role.setTenantId(133L);
        UserBusiness rights=new UserBusiness();rights.setValue("[262]");rights.setTenantId(null);
        when(bindings.getBasicData("133","UserRole")).thenReturn(Collections.singletonList(role));
        when(bindings.getBasicData("10","RoleFunctions")).thenReturn(Collections.singletonList(rights));
        Function feature=new Function();feature.setId(262L);feature.setNumber("010104");feature.setDeleteFlag("0");
        when(functions.getFunction()).thenReturn(Collections.singletonList(feature));
        assertTrue(StockAlertSettingsPermissionUtil.hasStockAlertPermission(request));
        rights.setValue("[261]");
        assertFalse(StockAlertSettingsPermissionUtil.hasStockAlertPermission(request));
        when(bindings.getBasicData("133","UserRole")).thenReturn(Collections.emptyList());
        assertFalse(StockAlertSettingsPermissionUtil.hasStockAlertPermission(request));
        verify(bindings,never()).checkIsValueExist(anyString(),anyString());
    }
}
