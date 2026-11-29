package com.seleneling.browser.script

/**
 * 把一个用户脚本包装成可注入的 JS（纯函数，便于测试）。
 * - URL 匹配在页面里做（@match/@include/@exclude 转成正则），所以可以统一用
 *   document-start 注入（WebViewCompat.addDocumentStartJavaScript，origin 规则 "*"）。
 * - 提供精简 GM API；GM_xmlhttpRequest / GM_notification 只有声明了 @grant 才会出现，
 *   且跨域请求由原生侧按「已授权域名」再检查一次（默认无授权 = 全部拒绝）。
 * - [token] 是本次进程内随机生成的脚本凭据，原生桥用它识别是哪个脚本在调用。
 */
object ScriptInjector {
    const val BRIDGE = "__LuoyueGM"

    fun payload(script: InstalledScript, token: String, source: String = script.source): String {
        val meta = script.meta
        val includes = (meta.matches + meta.includes).map { patternRegex(it) }
        val excludes = meta.excludes.map { patternRegex(it) }
        val wantsXhr = ScriptGrants.wants(meta.grants, ScriptGrants.GM_XML_HTTP_REQUEST)
        val wantsNotify = ScriptGrants.wants(meta.grants, ScriptGrants.GM_NOTIFICATION)
        val runner = when (meta.runAt) {
            RunAt.DOCUMENT_START -> "__run();"
            RunAt.DOCUMENT_END -> "if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',__run,{once:true});}else{__run();}"
            RunAt.DOCUMENT_IDLE -> "var __idle=function(){setTimeout(__run,0);};if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',__idle,{once:true});}else{__idle();}"
        }
        return buildString {
            append("(function(){\n")
            append("var __inc=").append(jsArray(includes)).append(",__exc=").append(jsArray(excludes)).append(";\n")
            append("var __h=location.href;var __t=function(r){try{return new RegExp(r).test(__h);}catch(e){return false;}};\n")
            append("if(!__inc.some(__t)||__exc.some(__t))return;\n")
            append("var __k=").append(jsString(script.id)).append(";window.__lyRan=window.__lyRan||{};if(window.__lyRan[__k])return;window.__lyRan[__k]=1;\n")
            append("var __T=").append(jsString(token)).append(",__B=window.").append(BRIDGE).append(";\n")
            append("var GM_info={script:{name:").append(jsString(meta.name)).append(",version:").append(jsString(meta.version.orEmpty()))
                .append(",namespace:").append(jsString(meta.namespace.orEmpty())).append("},scriptHandler:'落月'};\n")
            append("var __c={};try{__c=JSON.parse(__B?__B.getAll(__T):'{}')||{};}catch(e){}\n")
            append("function GM_getValue(k,d){return Object.prototype.hasOwnProperty.call(__c,k)?__c[k]:d;}\n")
            append("function GM_setValue(k,v){__c[k]=v;if(__B)__B.setValue(__T,String(k),JSON.stringify(v));}\n")
            append("function GM_deleteValue(k){delete __c[k];if(__B)__B.deleteValue(__T,String(k));}\n")
            append("function GM_listValues(){return Object.keys(__c);}\n")
            append("function GM_addStyle(css){var s=document.createElement('style');s.textContent=css;(document.head||document.documentElement).appendChild(s);return s;}\n")
            if (wantsNotify) {
                append("function GM_notification(d){if(__B)__B.notify(__T,typeof d==='string'?d:((d&&d.text)||''));}\n")
            }
            if (wantsXhr) {
                append("window.__lyXhr=window.__lyXhr||{};\n")
                append("window.__lyXhrDone=window.__lyXhrDone||function(id,r){var d=window.__lyXhr[id];delete window.__lyXhr[id];if(!d)return;")
                append("if(r.error){if(d.onerror)d.onerror({error:r.error,status:0});}else{var o={status:r.status,statusText:r.statusText,responseText:r.text,response:r.text,responseHeaders:r.headers,finalUrl:r.url,readyState:4};")
                append("if(d.responseType==='json'){try{o.response=JSON.parse(r.text);}catch(e){}}if(d.onload)d.onload(o);}};\n")
                append("function GM_xmlhttpRequest(d){var id=Math.random().toString(36).slice(2);window.__lyXhr[id]=d;var u;try{u=new URL(d.url,location.href).href;}catch(e){if(d.onerror)d.onerror({error:'bad url'});return {abort:function(){}};}")
                append("if(__B)__B.xhr(__T,id,JSON.stringify({method:d.method||'GET',url:u,headers:d.headers||{},data:d.data==null?null:String(d.data)}));return {abort:function(){delete window.__lyXhr[id];}};}\n")
            }
            append("var __run=function(){try{\n")
            append(source)
            append("\n}catch(e){console.error('[落月脚本] '+GM_info.script.name,e);}};\n")
            append(runner).append("\n})();")
        }
    }

    /**
     * 0.3.2：document-start 注入的 origin 规则。能从 @match 推出主机就只给这些 origin 注入，
     * 大脚本不会在无关网站上每次都被解析；推不出来（@include 正则、全站匹配等）退回 "*"。
     */
    fun originRules(meta: UserScriptMeta): Set<String> {
        if (meta.includes.isNotEmpty() || meta.matches.isEmpty()) return setOf("*")
        val out = linkedSetOf<String>()
        for (raw in meta.matches) {
            val p = raw.trim()
            val m = Regex("^(\\*|https?)://([^/]+)(/.*)?$").find(p) ?: return setOf("*")
            val scheme = m.groupValues[1]
            val host = m.groupValues[2]
            if (host == "*" || host.contains('?')) return setOf("*")
            val starCount = host.count { it == '*' }
            if (starCount > 1 || (starCount == 1 && !host.startsWith("*."))) return setOf("*")
            val schemes = if (scheme == "*") listOf("http", "https") else listOf(scheme)
            schemes.forEach {
                out += "$it://$host"
                if (host.startsWith("*.")) out += "$it://${host.removePrefix("*.")}" // *.a.com 也匹配 a.com 本身
            }
        }
        return out.ifEmpty { setOf("*") }
    }

    /** @match / @include 规则转成 JS 正则源码（沿用 UserScriptMatcher 的规则）。 */
    fun patternRegex(pattern: String): String {
        val p = pattern.trim()
        if (p == "<all_urls>" || p == "*") return "^https?://"
        if (p.length > 2 && p.startsWith("/") && p.endsWith("/")) return p.substring(1, p.length - 1)
        return UserScriptMatcher.globToRegex(p).pattern
    }

    fun jsString(s: String): String = buildString {
        append('"')
        s.forEach { c ->
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                '<' -> append("\\u003c")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }

    private fun jsArray(items: List<String>) = items.joinToString(",", "[", "]") { jsString(it) }
}
