package com.prostaterehab.app.data

/**
 * 随访时间点的唯一取值来源。
 *
 * 这些字符串会直接写入 survey_records.timePoint，并被导出 CSV、提醒通知、界面选项共同使用。
 * 以前字面量散落在多个文件里（且与 strings.xml 的文案不一致），一旦手写错一个字就会静默产生
 * 一个新的“时间点”，导出时同级数据被拆成两组，因此统一收敛到这里。
 */
object SurveyTimePoints {
    const val T0 = "T0基线"
    const val T1 = "T1（疗程后1月）"
    const val T2 = "T2（疗程后3月）"
    const val T3 = "T3（疗程后6月）"

    val ALL = listOf(T0, T1, T2, T3)
}
