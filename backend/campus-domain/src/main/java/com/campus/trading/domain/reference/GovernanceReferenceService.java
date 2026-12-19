package com.campus.trading.domain.reference;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.domain.order.OrderService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class GovernanceReferenceService {

    private final CollegeMapper collegeMapper;
    private final CategoryMapper categoryMapper;
    private final PickupPointMapper pickupPointMapper;
    private final AnnouncementMapper announcementMapper;

    public GovernanceReferenceService(
            CollegeMapper collegeMapper,
            CategoryMapper categoryMapper,
            PickupPointMapper pickupPointMapper,
            AnnouncementMapper announcementMapper
    ) {
        this.collegeMapper = collegeMapper;
        this.categoryMapper = categoryMapper;
        this.pickupPointMapper = pickupPointMapper;
        this.announcementMapper = announcementMapper;
    }

    public List<AnnouncementEntity> listPublishedAnnouncements() {
        Page<AnnouncementEntity> page = announcementMapper.selectPage(
                new Page<>(1, 20),
                new LambdaQueryWrapper<AnnouncementEntity>()
                        .eq(AnnouncementEntity::getPublished, true)
                        .orderByDesc(AnnouncementEntity::getPinned)
                        .orderByDesc(AnnouncementEntity::getCreatedAt)
                        .orderByDesc(AnnouncementEntity::getId)
        );
        return page != null && page.getRecords() != null ? page.getRecords() : List.of();
    }

    public List<AnnouncementEntity> listAllAnnouncements() {
        Page<AnnouncementEntity> page = announcementMapper.selectPage(
                new Page<>(1, 100),
                new LambdaQueryWrapper<AnnouncementEntity>()
                        .orderByDesc(AnnouncementEntity::getPinned)
                        .orderByDesc(AnnouncementEntity::getCreatedAt)
                        .orderByDesc(AnnouncementEntity::getId)
        );
        return page != null && page.getRecords() != null ? page.getRecords() : List.of();
    }

    public AnnouncementEntity createAnnouncement(
            Long adminId,
            String rawTitle,
            String rawContent,
            boolean pinned,
            boolean published
    ) {
        String title = requireTrimmed(rawTitle, 120, "公告标题");
        String content = requireTrimmed(rawContent, 5000, "公告内容");
        LocalDateTime now = LocalDateTime.now(OrderService.APP_ZONE);

        AnnouncementEntity entity = new AnnouncementEntity();
        entity.setTitle(title);
        entity.setContent(content);
        entity.setPinned(pinned);
        entity.setPublished(published);
        entity.setCreatedBy(adminId);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        announcementMapper.insert(entity);
        return entity;
    }

    public AnnouncementEntity updateAnnouncement(
            Long id,
            String rawTitle,
            String rawContent,
            boolean pinned,
            boolean published
    ) {
        AnnouncementEntity existing = announcementMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "公告不存在");
        }
        existing.setTitle(requireTrimmed(rawTitle, 120, "公告标题"));
        existing.setContent(requireTrimmed(rawContent, 5000, "公告内容"));
        existing.setPinned(pinned);
        existing.setPublished(published);
        existing.setUpdatedAt(LocalDateTime.now(OrderService.APP_ZONE));
        announcementMapper.updateById(existing);
        return existing;
    }

    public void deleteAnnouncement(Long id) {
        int deleted = announcementMapper.deleteById(id);
        if (deleted == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "公告不存在");
        }
    }

    public List<CollegeEntity> listAllColleges() {
        return collegeMapper.selectList(new LambdaQueryWrapper<CollegeEntity>()
                .orderByAsc(CollegeEntity::getSortOrder, CollegeEntity::getId));
    }

    public CollegeEntity createCollege(String rawCode, String rawName, Integer sortOrder) {
        String code = requireTrimmed(rawCode, 32, "学院编码").toUpperCase();
        String name = requireTrimmed(rawName, 64, "学院名称");
        CollegeEntity entity = new CollegeEntity();
        entity.setCode(code);
        entity.setName(name);
        entity.setEnabled(true);
        entity.setSortOrder(sortOrder != null ? sortOrder : 0);
        try {
            collegeMapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "学院编码已存在");
        }
        return entity;
    }

    public CollegeEntity toggleCollege(Long id, boolean enabled) {
        CollegeEntity entity = collegeMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "学院不存在");
        }
        entity.setEnabled(enabled);
        collegeMapper.updateById(entity);
        return entity;
    }

    public List<CategoryEntity> listAllCategories() {
        return categoryMapper.selectList(new LambdaQueryWrapper<CategoryEntity>()
                .orderByAsc(CategoryEntity::getSortOrder, CategoryEntity::getId));
    }

    public CategoryEntity createCategory(String rawCode, String rawName, Integer sortOrder) {
        String code = requireTrimmed(rawCode, 32, "分类编码").toUpperCase();
        String name = requireTrimmed(rawName, 64, "分类名称");
        CategoryEntity entity = new CategoryEntity();
        entity.setCode(code);
        entity.setName(name);
        entity.setEnabled(true);
        entity.setSortOrder(sortOrder != null ? sortOrder : 0);
        try {
            categoryMapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "分类编码已存在");
        }
        return entity;
    }

    public CategoryEntity toggleCategory(Long id, boolean enabled) {
        CategoryEntity entity = categoryMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "分类不存在");
        }
        entity.setEnabled(enabled);
        categoryMapper.updateById(entity);
        return entity;
    }

    public List<PickupPointEntity> listAllPickupPoints() {
        return pickupPointMapper.selectList(new LambdaQueryWrapper<PickupPointEntity>()
                .orderByAsc(PickupPointEntity::getSortOrder, PickupPointEntity::getId));
    }

    public PickupPointEntity createPickupPoint(Long collegeId, String rawName, String rawDesc, Integer sortOrder) {
        String name = requireTrimmed(rawName, 100, "自提点名称");
        String desc = rawDesc != null && !rawDesc.isBlank() ? requireTrimmed(rawDesc, 255, "位置描述") : null;
        if (collegeId != null && collegeMapper.selectById(collegeId) == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "关联学院不存在");
        }
        PickupPointEntity entity = new PickupPointEntity();
        entity.setCollegeId(collegeId);
        entity.setName(name);
        entity.setLocationDesc(desc);
        entity.setEnabled(true);
        entity.setSortOrder(sortOrder != null ? sortOrder : 0);
        pickupPointMapper.insert(entity);
        return entity;
    }

    public PickupPointEntity togglePickupPoint(Long id, boolean enabled) {
        PickupPointEntity entity = pickupPointMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "自提点不存在");
        }
        entity.setEnabled(enabled);
        pickupPointMapper.updateById(entity);
        return entity;
    }

    private String requireTrimmed(String raw, int maxLen, String fieldLabel) {
        String trimmed = raw != null ? raw.trim() : "";
        if (trimmed.isEmpty() || trimmed.length() > maxLen) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, fieldLabel + "长度须在 1 至 " + maxLen + " 字之间");
        }
        return trimmed;
    }
}
