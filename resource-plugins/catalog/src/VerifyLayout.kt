package com.cloud123.app.ui.resource

import android.webkit.WebView
import org.json.JSONObject

internal fun verifyHeading(name: String, isPlugin: Boolean): String {
    val site = name.trim().removeSuffix("网页源").trimEnd()
    val action = if (isPlugin) "网页登录" else "网页验证"
    return if (site.isBlank()) action else "$site · $action"
}

internal fun canAdjustLoginLayout(origin: String, url: String, marker: String?): Boolean =
    marker == "form" && origin.isNotEmpty() && origin == pluginOrigin(url)

/** 等页面绘制就绪后请求一帧，不派发触摸事件，也不改变输入焦点。 */
internal fun WebView.redrawLogin(id: Long, isCurrent: () -> Boolean) {
    if (!isAttachedToWindow || !isCurrent()) return
    postInvalidateOnAnimation()
    postVisualStateCallback(id, object : WebView.VisualStateCallback() {
        override fun onComplete(requestId: Long) {
            if (isAttachedToWindow && isCurrent()) postInvalidateOnAnimation()
        }
    })
}

/** 仅修复同站登录页的显示层级。保留原弹窗、背景的点击处理和用户手动确认。 */
internal fun loginLayoutScript(origin: String): String = """(function(){
    if (window.top !== window || location.origin !== ${JSONObject.quote(origin)} ||
        !document.querySelector('form input[type=password]')) return;
    const adjust = () => {
        const width = innerWidth, height = innerHeight;
        const top = document.elementFromPoint(width/2,height/2);
        if (!top || !top.matches('.modal-background,.modal-backdrop,.modal-overlay,[data-dialog-backdrop]')) return;
        const bounds = top.getBoundingClientRect();
        if (bounds.width < width*.9 || bounds.height < height*.9) return;
        const dialog = top.closest('.modal.is-active,.modal.show,[role=dialog],[aria-modal=true],dialog[open]');
        if (!dialog) return;
        const panel = dialog.querySelector('.modal-card,.modal-dialog,.modal-content,[role=document]');
        if (!panel) {
            // 只剩暗色背景时仍保留遮挡和原有交互，不替用户关闭或确认。
            if (top.childElementCount === 0 && !top.textContent.trim() && !dialog.querySelector('iframe,button,a,input')) {
                top.style.setProperty('background-color','rgba(0,0,0,.42)','important');
            }
            return;
        }
        if (panel.parentElement !== top.parentElement || !panel.getClientRects().length) return;
        const r = panel.getBoundingClientRect();
        if (r.width < 1 || r.height < 1 || getComputedStyle(panel).visibility !== 'visible') return;
        const x = Math.max(0, Math.min(width-1, r.left+r.width/2));
        const y = Math.max(0, Math.min(height-1, r.top+r.height/2));
        if (document.elementFromPoint(x,y) !== top) return;
        if (r.top >= height || r.bottom <= 0 || r.left >= width || r.right <= 0) {
            panel.style.setProperty('position','fixed','important');
            panel.style.setProperty('inset','0','important');
            panel.style.setProperty('margin','auto','important');
            panel.style.setProperty('height','fit-content','important');
            panel.style.setProperty('max-height','90vh','important');
            panel.style.setProperty('max-width','94vw','important');
            panel.style.setProperty('overflow','auto','important');
            panel.style.setProperty('transform','none','important');
        }
        if (getComputedStyle(panel).position === 'static') panel.style.setProperty('position','relative','important');
        const z = parseInt(getComputedStyle(top).zIndex,10) || 0;
        panel.style.setProperty('z-index',String(z+1),'important');
    };
    adjust();
    [250,900,1800,3500].forEach(ms => setTimeout(adjust,ms));
})()"""
