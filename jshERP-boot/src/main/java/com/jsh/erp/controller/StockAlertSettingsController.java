package com.jsh.erp.controller;

import com.alibaba.fastjson.JSONObject;
import com.jsh.erp.datasource.entities.User;
import com.jsh.erp.service.StockAlertSettingsService;
import com.jsh.erp.service.UserService;
import com.jsh.erp.utils.BaseResponseInfo;
import com.jsh.erp.utils.StockAlertSettingsPermissionUtil;
import org.springframework.web.bind.annotation.*;
import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;
import java.util.Map;

@RestController
@RequestMapping("/stockAlertSettings")
public class StockAlertSettingsController {
    @Resource private StockAlertSettingsService settings;
    @Resource private UserService userService;

    @GetMapping
    public BaseResponseInfo get(HttpServletRequest request) throws Exception {
        BaseResponseInfo res = new BaseResponseInfo();
        User user = userService.getCurrentUser();
        if (user == null || user.getTenantId()==null || user.getTenantId()<=0 || !StockAlertSettingsPermissionUtil.hasStockAlertPermission(request)) {
            res.code=403; res.data="没有当前公司库存预警权限"; return res;
        }
        Map<String,Object> data = settings.get(user.getTenantId());
        data.put("canEdit",user.getId().equals(user.getTenantId()));
        res.code=200; res.data=data; return res;
    }

    @PostMapping
    public BaseResponseInfo save(@RequestBody JSONObject body, HttpServletRequest request) throws Exception {
        BaseResponseInfo res = new BaseResponseInfo();
        User user = userService.getCurrentUser();
        if (user == null || user.getTenantId()==null || user.getTenantId()<=0 || !user.getId().equals(user.getTenantId()) || !StockAlertSettingsPermissionUtil.hasStockAlertPermission(request)) {
            res.code=403; res.data="仅具备库存预警权限的公司主账号可以修改"; return res;
        }
        try {
            if (body.containsKey("tenantId") || body.containsKey("tenant_id")) throw new IllegalArgumentException("不能指定其他公司");
            Object months = body.get("months");
            if (!(months instanceof Integer)) throw new IllegalArgumentException("预警周期必须为1至24个月的整数");
            res.data=settings.save(user.getTenantId(),user.getId(),(Integer)months,body.getLong("version"));
            res.code=200;
        } catch (IllegalArgumentException e) { res.code=400; res.data=e.getMessage(); }
          catch (IllegalStateException e) { res.code=409; res.data=e.getMessage(); }
        return res;
    }
}
