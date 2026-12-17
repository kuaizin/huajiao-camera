package com.kuaizi.zoetrope;

/**
 * 首页「知名动画胶」馆藏数据（v2.0）。
 *
 * <p>「动画胶」= Zoetrope Picture Disc（走马灯画胶 / 动态画胶）：盘面按同心圆
 * 印着连续动画帧，33⅓ 转/分旋转、配合手机 60fps 或 30fps 拍摄时画面就会动起来。
 *
 * <p>这里只收录真实发行过的动画胶，封面均为唱片公司 / 官方渠道 / 零售商的
 * 真实产品照片（不是绘制或生成的示意图），放在 {@code res/drawable-nodpi/cover_*.jpg}。
 * 图片与资料核对日期：2026-12-17。
 */
final class DiscCollection {

    private DiscCollection() {
    }

    static final class Item {
        final String title;      // 中文名 / 主标题
        final String sub;        // 英文名 · 版本
        final String meta;       // 年份 · 厂牌 / 限量（一行小标签）
        final int coverRes;
        final String desc;       // 详细介绍
        final String highlight;  // 动画看点
        final String tip;        // 用画胶相机拍它的小贴士

        Item(String title, String sub, String meta, int coverRes,
             String desc, String highlight, String tip) {
            this.title = title;
            this.sub = sub;
            this.meta = meta;
            this.coverRes = coverRes;
            this.desc = desc;
            this.highlight = highlight;
            this.tip = tip;
        }
    }

    /** 首页引言：什么是动画胶（通俗版）。 */
    static final String INTRO_TITLE = "什么是动画胶？";

    static final String INTRO_BODY =
            "动画胶（Zoetrope Picture Disc，也叫走马灯画胶、动态画胶）是一张「会动」的黑胶唱片："
                    + "盘面按同心圆印着一圈圈连续的动画画面。\n"
                    + "唱片以 33⅓ 转/分旋转时，每秒转 1.8 圈；用手机 60fps 拍下来，"
                    + "一帧接一帧的纹样就连成了动画。有些画面按 54 格/圈设计，"
                    + "30fps 正好每帧跳一格，会得到另一种锁相走马灯的质感。\n"
                    + "画胶相机的整圆 / 半圆 / 四分之一圆取景框和 60fps / 30fps 档位，"
                    + "就是为把这张盘拍好而准备的。";

    static final String SECTION_HINT = "点封面看详细介绍";

    static final Item[] ITEMS = new Item[]{

            new Item(
                    "查理·布朗的圣诞节",
                    "A Charlie Brown Christmas (Zoetrope Picture Disc)",
                    "2025 · Vince Guaraldi Trio · Craft Recordings",
                    R.drawable.cover_charlie,
                    "为纪念《查理·布朗的圣诞节》开播 60 周年与《花生漫画》75 周年，"
                            + "Craft Recordings 首次把这张爵士圣诞经典做成双面 Zoetrope 图案胶。"
                            + "A 面是查理·布朗和小伙伴们在雪地里围成一圈唱圣诞歌的画面，"
                            + "B 面是施罗德弹钢琴、露西和史努比围在琴边——每一面各排了五段会「动」的走马灯场景。",
                    "最经典的是雪地里一排孩子和史努比：唱片一转，"
                            + "他们就像沿着圆环慢慢走起来，圣诞树和雪花也跟着转。"
                            + "原厂写明：用手机以 30fps 拍，动画就会浮现。",
                    "盘面以雪白、深蓝为主，白色区域容易过曝，拍的时候把曝光压低一点；"
                            + "整圆取景 + 30fps 锁相档，正好对上原厂推荐的帧率。"),

            new Item(
                    "这是伟大的南瓜，查理·布朗",
                    "It's the Great Pumpkin, Charlie Brown (Zoetrope Picture Disc)",
                    "2026 · 60 周年 · Craft Recordings · 45 转",
                    R.drawable.cover_pumpkin,
                    "为纪念 1966 年万圣节特别篇开播 60 周年，Craft Recordings 推出这张"
                            + "45 转的 Zoetrope 图案胶——该原声第一次有动画胶版本。"
                            + "Vince Guaraldi 的〈The Great Pumpkin Waltz〉〈Graveyard Theme〉"
                            + "〈Linus and Lucy〉都在里面，盘面把南瓜地和「Welcome Great Pumpkin」"
                            + "的经典画面一圈圈印了上去。",
                    "45 转/分比 33 转快，动画节奏也更欢快；"
                            + "盘套上直接印着「Play at 45 RPM to unlock the full experience」。"
                            + "原厂同样建议用手机 30fps 拍。",
                    "唱机一定要切到 45 转；盘面是橙、粉、紫的大色块，光线要匀。"
                            + "整圆取景，先试 30fps，再试 60fps 看手感。"),

            new Item(
                    "花样年华",
                    "In the Mood for Love (WKW OST) · Zoetrope Picture Disc",
                    "2025 · 王家卫 · 环球唱片（香港）· 33⅓ 转",
                    R.drawable.cover_mood,
                    "王家卫亲自挑选 4K 修复版里的珍贵片段，由环球唱片（香港）于 2025 年 8 月"
                            + "推出为 Zoetrope 图案胶：180g、Abbey Road Studios 制式音质、欧洲生产、限量发售。"
                            + "全碟收录〈Yumeji's Theme〉〈Angkor Wat Theme〉与片中戏曲、"
                            + "Nat King Cole 的〈Quizás, Quizás, Quizás〉等。",
                    "旗袍、走廊、路灯、被放慢的瞬间——这些画面被拆进同心圆里。"
                            + "旋转时，背影在暖红灯影中缓缓走过，像一段永远走不完的走廊。",
                    "暗红与暖金色调，环境光别直射盘面；"
                            + "整圆取景、60fps 连续动画档，最能拍出慢镜的流动感。"),

            new Item(
                    "重庆森林",
                    "Chungking Express (WKW OST) · Zoetrope Picture Disc",
                    "2026 · 王家卫 · 环球唱片（香港）· 33⅓ 转",
                    R.drawable.cover_chungking,
                    "王家卫亲自挑选 4K 修复片段制作的 Zoetrope 系列之一，"
                            + "由环球唱片（香港）于 2026 年 6 月发行，欧洲压制、限量发售。"
                            + "原声收录王菲〈夢中人〉〈胡思亂想〉、The Mamas & The Papas"
                            + "〈California Dreamin'〉、The Flying Pickets〈Only You〉等。",
                    "霓虹色块、雨夜与奔跑的镜头被逐帧排进同心圆；"
                            + "唱片转起来，颜色的流动感特别强，像一段永远放不完的梦。",
                    "盘面颜色杂、高光容易糊，建议关掉顶灯只留侧光；"
                            + "整圆或半圆取景，60fps 连续动画档。"),

            new Item(
                    "虹猫蓝兔七侠传 · 二十周年",
                    "虹猫蓝兔七侠传 二十周年纪念动画胶",
                    "2026 · 魔池音乐 · 限量 1314 份 · 33⅓ 转",
                    R.drawable.cover_hmlt,
                    "《虹猫蓝兔七侠传》二十周年纪念专辑的动画胶版本，2026 年 5 月 6 日发行。"
                            + "180g、33⅓ 转，限量 1314 份独立编码；没有用传统黑胶封套，而是"
                            + "「镂空黑胶封套」——以水墨张家界群山为底，附 7 张七侠人物大插页，"
                            + "想让谁陪你「行走江湖」，就把那一页放进封套中央。",
                    "播〈人生不过一百年〉〈心中想的还是他〉〈七剑合璧〉这些原声时，"
                            + "盘面同心圆上的画面开始转动。这是国产动画原声里少见的一张动画胶。",
                    "盘面是深色山水配彩边，光线要打足；"
                            + "整圆取景 + 60fps，七侠策马的连续动作会看得更清楚。"),

            new Item(
                    "Radical Optimism",
                    "Dua Lipa · Zoetrope Picture Disc",
                    "2024 · Blood Records 独家 · 限量 5000 · 33⅓ 转",
                    R.drawable.cover_dualipa,
                    "Dua Lipa 第三张专辑《Radical Optimism》的 Blood Records 独家 Zoetrope 图案胶，"
                            + "2024 年 5 月 3 日发行，全球限量 5000 张、逐张手写编号；"
                            + "在 Abbey Road Studios 刻片、德国压制。收录〈Houdini〉"
                            + "〈Training Season〉〈Illusion〉等。",
                    "盘面正中是一圈白色圆环，向外排满人物剪影与「radical optimism」字样；"
                            + "旋转时文字和身影一层层套在一起，像万花筒。",
                    "黑白对比强、盘心有大片纯黑，测光时别只测黑心；"
                            + "整圆取景 + 60fps 最稳。"),

            new Item(
                    "Future Nostalgia",
                    "Dua Lipa · Zoetrope Picture Disc",
                    "2024 · Blood Records 独家 · 限量 10,000 · 33⅓ 转",
                    R.drawable.cover_futurenostalgia,
                    "Dua Lipa 第二张专辑《Future Nostalgia》的 Zoetrope 图案胶，"
                            + "Blood Records 独家限量 10,000 张，以 2020 年首版母带重新压制。"
                            + "〈Don't Start Now〉〈Levitating〉〈Physical〉"
                            + "〈Break My Heart〉分列 A / B 两面。",
                    "紫银色的同心圆动画配上专辑的复古未来感，"
                            + "转起来像一颗旋转的迪斯科球，是 Blood Records 最早出圈的动画胶之一。",
                    "紫色与银色反光强，避开直射光；整圆取景、60fps，"
                            + "想拍出「霓虹灯球」的味道可以试试 30fps。"),

            new Item(
                    "GUTS (Spilled)",
                    "Olivia Rodrigo · Zoetrope Picture Disc 2LP",
                    "2024 · Blood Records 独家 · 限量 10,000 · 双张",
                    R.drawable.cover_guts,
                    "Olivia Rodrigo《GUTS》扩充版《GUTS (spilled)》的 Blood Records 独家"
                            + "Zoetrope 图案胶，双张 2LP、限量 10,000 套。"
                            + "除原专辑曲目外还收录〈Obsessed〉〈So American〉"
                            + "〈Girl I've Always Been〉等加曲。",
                    "紫色盘面里排满一圈圈手绘与碎片化的动画帧，"
                            + "从盘心向外越转越密，双张每面图案都不一样。",
                    "双张要分面看，先拍 A 面；紫色盘面偏暗，光线打亮一点；"
                            + "整圆取景 + 60fps。"),
    };
}
