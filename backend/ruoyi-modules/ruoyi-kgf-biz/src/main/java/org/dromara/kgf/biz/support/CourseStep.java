package org.dromara.kgf.biz.support;

/** kgf_course.step 的取值：生成阶段 parse → generate → evaluate → compliance → review；发布阶段 translate → speech → selfcheck → ledger → done。 */
public final class CourseStep {

    public static final String PARSE = "parse";
    public static final String GENERATE = "generate";
    public static final String EVALUATE = "evaluate";
    public static final String COMPLIANCE = "compliance";
    public static final String REVIEW = "review";
    public static final String TRANSLATE = "translate";
    /** 发布前人工试听确认；当前版本在正式语音合成前停留在此门。 */
    public static final String VOICE_PREVIEW = "voice_preview";
    public static final String SPEECH = "speech";
    /** 语音自检：字节核对与识别回测，在语音与字幕之后、存证之前。 */
    public static final String SELFCHECK = "selfcheck";
    public static final String LEDGER = "ledger";
    public static final String DONE = "done";

    private CourseStep() {
    }
}
