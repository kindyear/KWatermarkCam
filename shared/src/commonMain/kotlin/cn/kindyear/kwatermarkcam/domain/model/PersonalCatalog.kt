package cn.kindyear.kwatermarkcam.domain.model

/** Only stable template and field IDs are persisted. Resource handles are local to each build. */
enum class CatalogText(val chinese: String) {
    default_company("建设工程有限公司"),
    default_note("现场施工记录"),
    default_project("建设工程项目"),
    description_attendance("到岗记录 · 蓝色卡片与醒目时间"),
    description_construction("工程现场 · 清晰字段与金色标记"),
    description_daily("日常一刻 · 简洁时间与地点"),
    description_delivery("配送留证 · 温暖票据样式"),
    description_inspection("设备检查 · 浅色分隔表单"),
    description_property("交付与验房 · 清爽蓝色记录卡"),
    description_safety("隐患检查 · 醒目红色标记"),
    description_travel("沿途见闻 · 无底板的轻盈文字"),
    description_work("工作进度 · 绿色任务日志"),
    field_address("拍摄地点"),
    field_asset("设备名称"),
    field_caption("随手记"),
    field_check_area("检查区域"),
    field_company("施工单位"),
    field_construction_company("建设公司"),
    field_delivery_no("运单 / 物品"),
    field_delivery_status("签收状态"),
    field_design_company("设计公司"),
    field_destination("目的地"),
    field_employee("姓名"),
    field_handover_status("验收结果"),
    field_inspector("检查人员"),
    field_moment("日常记录"),
    field_note("备注"),
    field_photographer("拍摄人员"),
    field_progress("进度说明"),
    field_project("工程名称"),
    field_property("房屋 / 房间"),
    field_receiver("签收人员"),
    field_safety_status("安全情况"),
    field_status("检查结果"),
    field_supervision_company("监理公司"),
    field_task("任务 / 项目"),
    field_team("团队 / 部门"),
    field_time("拍摄时间"),
    template_attendance("考勤打卡"),
    template_construction("工程项目"),
    template_daily("生活日常"),
    template_delivery("物流签收"),
    template_inspection("设备巡检"),
    template_property("房屋验收"),
    template_safety("安全巡查"),
    template_travel("旅行纪实"),
    template_work("工作记录"),
}

class PersonalCatalog(
    private val resource: (CatalogText) -> Int = { it.ordinal },
    private val textOf: (CatalogText) -> String = { it.chinese },
) {
    private fun time(order: Int = 0) = WatermarkField("time", resource(CatalogText.field_time), FieldType.DATE_TIME, editable = false, order = order)
    private fun address(order: Int) = WatermarkField("address", resource(CatalogText.field_address), FieldType.ADDRESS, order = order)
    private fun text(id: String, label: Int, order: Int, default: String = "") = WatermarkField(id, label, FieldType.TEXT, default, order = order)
    val templates = listOf(
        WatermarkTemplate("construction-default", resource(CatalogText.template_construction), listOf(
            time(), text("project", resource(CatalogText.field_project), 1, textOf(CatalogText.default_project)),
            text("company", resource(CatalogText.field_company), 2, textOf(CatalogText.default_company)),
            text("supervision_company", resource(CatalogText.field_supervision_company), 3),
            text("design_company", resource(CatalogText.field_design_company), 4),
            text("construction_company", resource(CatalogText.field_construction_company), 5), address(6),
            text("photographer", resource(CatalogText.field_photographer), 7), text("note", resource(CatalogText.field_note), 8, textOf(CatalogText.default_note)),
        ), descriptionRes = resource(CatalogText.description_construction), category = TemplateCategory.CONSTRUCTION),
        WatermarkTemplate("attendance-clock", resource(CatalogText.template_attendance), listOf(
            time(), text("photographer", resource(CatalogText.field_employee), 1), text("team", resource(CatalogText.field_team), 2), address(3), text("note", resource(CatalogText.field_note), 4),
        ), WatermarkLayoutSpec(widthFraction = .65f, maxWidthOn1080 = 710f, paddingOn1080 = 30f, fontOn1080 = 34f, style = WatermarkStyle.ATTENDANCE), resource(CatalogText.description_attendance)),
        WatermarkTemplate("inspection-record", resource(CatalogText.template_inspection), listOf(
            text("asset", resource(CatalogText.field_asset), 0), time(1), address(2), text("status", resource(CatalogText.field_status), 3), text("photographer", resource(CatalogText.field_inspector), 4), text("note", resource(CatalogText.field_note), 5),
        ), WatermarkLayoutSpec(widthFraction = .72f, maxWidthOn1080 = 790f, paddingOn1080 = 28f, style = WatermarkStyle.INSPECTION), resource(CatalogText.description_inspection)),
        WatermarkTemplate("work-log", resource(CatalogText.template_work), listOf(
            text("project", resource(CatalogText.field_task), 0), time(1), text("company", resource(CatalogText.field_team), 2), address(3), text("photographer", resource(CatalogText.field_photographer), 4), text("note", resource(CatalogText.field_progress), 5),
        ), WatermarkLayoutSpec(widthFraction = .74f, maxWidthOn1080 = 810f, style = WatermarkStyle.WORK_LOG), resource(CatalogText.description_work)),
        WatermarkTemplate("travel-postcard", resource(CatalogText.template_travel), listOf(
            text("place", resource(CatalogText.field_destination), 0), time(1), address(2), text("note", resource(CatalogText.field_caption), 3),
        ), WatermarkLayoutSpec(widthFraction = .68f, maxWidthOn1080 = 740f, fontOn1080 = 34f, style = WatermarkStyle.TRAVEL), resource(CatalogText.description_travel), category = TemplateCategory.LIFE),
        WatermarkTemplate("property-handover", resource(CatalogText.template_property), listOf(
            text("project", resource(CatalogText.field_property), 0), time(1), address(2), text("status", resource(CatalogText.field_handover_status), 3), text("photographer", resource(CatalogText.field_inspector), 4), text("note", resource(CatalogText.field_note), 5),
        ), WatermarkLayoutSpec(widthFraction = .72f, style = WatermarkStyle.PROPERTY), resource(CatalogText.description_property), category = TemplateCategory.CONSTRUCTION),
        WatermarkTemplate("safety-patrol", resource(CatalogText.template_safety), listOf(
            text("place", resource(CatalogText.field_check_area), 0), time(1), address(2), text("status", resource(CatalogText.field_safety_status), 3), text("photographer", resource(CatalogText.field_inspector), 4), text("note", resource(CatalogText.field_note), 5),
        ), WatermarkLayoutSpec(widthFraction = .70f, paddingOn1080 = 30f, style = WatermarkStyle.SAFETY), resource(CatalogText.description_safety), category = TemplateCategory.CONSTRUCTION),
        WatermarkTemplate("delivery-receipt", resource(CatalogText.template_delivery), listOf(
            text("asset", resource(CatalogText.field_delivery_no), 0), time(1), address(2), text("photographer", resource(CatalogText.field_receiver), 3), text("status", resource(CatalogText.field_delivery_status), 4), text("note", resource(CatalogText.field_note), 5),
        ), WatermarkLayoutSpec(widthFraction = .68f, style = WatermarkStyle.DELIVERY), resource(CatalogText.description_delivery)),
        WatermarkTemplate("daily-moment", resource(CatalogText.template_daily), listOf(
            time(), text("place", resource(CatalogText.field_moment), 1), address(2), text("note", resource(CatalogText.field_caption), 3),
        ), WatermarkLayoutSpec(widthFraction = .64f, fontOn1080 = 36f, paddingOn1080 = 28f, style = WatermarkStyle.MINIMAL), resource(CatalogText.description_daily), category = TemplateCategory.LIFE),
    )
}
