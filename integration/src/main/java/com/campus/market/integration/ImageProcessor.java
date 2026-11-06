package com.campus.market.integration;

/**
 * 图片处理（需求文档 2、10：上傳前壓縮、去除 EXIF 位置信息、可選水印防盜圖）。
 *
 * <p>模拟实现的边界很重要：<b>它可以真的读文件头判断格式</b>（那不需要第三方服务），
 * 但<b>不做重编码、不去 EXIF、不加水印</b>——那些需要真实的图像库与安全审计，
 * 假装做了会让"隐私要求已满足"变成假话。所以这里明确返回"未处理"并说明原因，
 * 由调用方决定（本系统目前只记录，不改写原图）。
 */
public interface ImageProcessor {

    /** 处理结果。{@code processed=false} 表示原图未被改动。 */
    record ProcessResult(String detectedFormat, int width, int height, boolean strippedExif, boolean watermarked,
                         boolean processed, String note) {}

    /** 按文件头识别格式并读出尺寸（这两件事不需要第三方库）。 */
    ProcessResult inspect(byte[] bytes);
}
