package com.campus.trading.api.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.trading.common.api.Result;
import com.campus.trading.domain.reference.AnnouncementEntity;
import com.campus.trading.domain.reference.CategoryEntity;
import com.campus.trading.domain.reference.CategoryMapper;
import com.campus.trading.domain.reference.CollegeEntity;
import com.campus.trading.domain.reference.CollegeMapper;
import com.campus.trading.domain.reference.GovernanceReferenceService;
import com.campus.trading.domain.reference.PickupPointEntity;
import com.campus.trading.domain.reference.PickupPointMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/reference")
public class ReferenceController {

    private final CollegeMapper collegeMapper;
    private final CategoryMapper categoryMapper;
    private final PickupPointMapper pickupPointMapper;
    private final GovernanceReferenceService governanceReferenceService;

    public ReferenceController(
            CollegeMapper collegeMapper,
            CategoryMapper categoryMapper,
            PickupPointMapper pickupPointMapper,
            GovernanceReferenceService governanceReferenceService
    ) {
        this.collegeMapper = collegeMapper;
        this.categoryMapper = categoryMapper;
        this.pickupPointMapper = pickupPointMapper;
        this.governanceReferenceService = governanceReferenceService;
    }

    @GetMapping("/announcements")
    public Result<List<AnnouncementEntity>> announcements() {
        return Result.ok(governanceReferenceService.listPublishedAnnouncements());
    }

    @GetMapping("/bootstrap")
    public Result<BootstrapReferenceResponse> bootstrap() {
        List<CollegeEntity> colleges = collegeMapper.selectList(new LambdaQueryWrapper<CollegeEntity>()
                .eq(CollegeEntity::getEnabled, true)
                .orderByAsc(CollegeEntity::getSortOrder, CollegeEntity::getId));
        List<CategoryEntity> categories = categoryMapper.selectList(new LambdaQueryWrapper<CategoryEntity>()
                .eq(CategoryEntity::getEnabled, true)
                .orderByAsc(CategoryEntity::getSortOrder, CategoryEntity::getId));
        List<PickupPointEntity> pickupPoints = pickupPointMapper.selectList(new LambdaQueryWrapper<PickupPointEntity>()
                .eq(PickupPointEntity::getEnabled, true)
                .orderByAsc(PickupPointEntity::getSortOrder, PickupPointEntity::getId));
        return Result.ok(new BootstrapReferenceResponse(colleges, categories, pickupPoints));
    }

    public record BootstrapReferenceResponse(
            List<CollegeEntity> colleges,
            List<CategoryEntity> categories,
            List<PickupPointEntity> pickupPoints
    ) { }
}
