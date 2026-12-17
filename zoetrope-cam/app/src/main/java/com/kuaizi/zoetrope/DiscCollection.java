package com.kuaizi.zoetrope;

/**
 * 首页「知名动画胶」馆藏数据（v2.0）。
 *
 * <p>「动画胶」= Zoetrope Picture Disc（走马灯画胶 / 动态画胶）：盘面按同心圆
 * 印着连续动画帧，33⅓ 转/分旋转、配合手机 60fps 或 30fps 拍摄时画面就会动起来。
 *
 * <p>这里只收录真实发行过的动画胶，封面均为唱片公司 / 官方渠道 / 零售商的
 * 真实产品照片（不是绘制或生成的示意图），放在 {@code res/drawable-nodpi/cover_*.jpg}。
 * 图片与资料核对日期：2026-12-18。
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
                    "玩具总动员：飞向宇宙，浩瀚无垠",
                    "Toy Story: Songs to Infinity and Beyond (Zoetrope Picture Disc)",
                    "2025 · 30 周年 · Walt Disney Records · 33⅓ 转",
                    R.drawable.cover_toystory,
                    "为纪念《玩具总动员》上映 30 周年，Walt Disney Records 于 2025 年推出这张"
                            + "30 周年限量 Zoetrope 画胶（欧洲 6 月 20 日、北美 7 月 18 日），折页封套附印刷内袋。"
                            + "全碟 9 首歌均出自 Randy Newman 之手，横跨系列四部电影："
                            + "〈You've Got a Friend in Me〉〈Strange Things〉〈I Will Go Sailing No More〉、"
                            + "Sarah McLachlan〈When She Loved Me〉、Riders in the Sky〈Woody's Roundup〉、"
                            + "Gipsy Kings〈You've Got a Friend in Me (Para El Buzz Español)〉、"
                            + "〈We Belong Together〉〈I Can't Let You Throw Yourself Away〉"
                            + "与 Chris Stapleton〈The Ballad of the Lonesome Cowboy〉。"
                            + "封套用上珍贵概念图与新绘插画，盘心是皮克斯 Luxo Jr. 小球标志。",
                    "A 面盘心是一颗红色五角星，外圈红黄蓝同心圆里排满胡迪、巴斯光年、牧羊女等角色；"
                            + "B 面换成紫色盘面，巴斯光年一圈圈向外排开。转起来时，玩具们像沿着圆环一起出动。"
                            + "官方建议用手机 30fps 拍摄就能看到动画。",
                    "A 面红黄亮色多、B 面紫底偏暗，拍之前把曝光点放在盘心亮色环上；"
                            + "整圆取景 + 30fps 锁相档先试，再切 60fps 对比。"),

            new Item(
                    "魔发奇缘",
                    "Songs from Tangled (Zoetrope Picture Disc) · 15 周年",
                    "2025 · 15 周年 · Walt Disney Records · 33⅓ 转",
                    R.drawable.cover_tangled,
                    "迪士尼第 50 部动画长片《魔发奇缘》迎来上映 15 周年，Walt Disney Records 于 2025 年 8 月 29 日"
                            + "推出这张特别收藏版 Zoetrope 画胶，折页封套内附概念图与内袋插画。"
                            + "收录 Alan Menken 作曲、Glenn Slater 作词的 9 首原声：Mandy Moore〈When Will My Life Begin?〉"
                            + "及两段 Reprise、Donna Murphy〈Mother Knows Best〉及 Reprise、群星〈I've Got a Dream〉、"
                            + "Mandy Moore 与 Zachary Levi 对唱〈I See the Light〉、〈Healing Incantation〉，"
                            + "以及 Grace Potter 的片尾曲〈Something That I Want〉。盘面动画由 Drew Tetz 设计。",
                    "A 面盘心是粉紫色太阳徽记，橙粉色同心圆里排满乐佩、弗林·莱德等角色画面；"
                            + "B 面是紫金色的天灯场景，金色太阳居中、四周一圈圈排满天灯——"
                            + "转起来像整片灯海在夜空里缓缓升起。",
                    "天灯面是深紫配金点，关掉顶灯用侧光，别让金色反光糊成一片；"
                            + "整圆取景，60fps 连续档和 30fps 锁相档都值得试。另一面橙金色调偏暖，曝光压低一点。"),

            new Item(
                    "冰雪奇缘",
                    "Frozen: The Songs (Zoetrope Picture Disc) · 10 周年",
                    "2023 · 10 周年 · Walt Disney Records · 33⅓ 转",
                    R.drawable.cover_frozen,
                    "为庆祝《冰雪奇缘》上映 10 周年，Walt Disney Records 推出这张 10 周年纪念 Zoetrope 画胶"
                            + "（封套贴纸写着「Disney FROZEN 10 Zoetrope Vinyl」）。"
                            + "收录片中 9 首歌：Cast〈Frozen Heart〉、Kristen Bell 等〈Do You Want to Build a Snowman?〉、"
                            + "Idina Menzel 与 Kristen Bell〈For the First Time in Forever〉、〈Love Is an Open Door〉、"
                            + "Idina Menzel〈Let It Go〉、Jonathan Groff〈Reindeer(s) Are Better Than People〉、"
                            + "Josh Gad〈In Summer〉、〈For the First Time in Forever (Reprise)〉、〈Fixer Upper〉，"
                            + "以及 Demi Lovato 演唱的〈Let It Go〉单曲版；词曲均由 Kristen Anderson-Lopez 与 Robert Lopez 创作。",
                    "深蓝底色上，盘面同心圆印着冰晶雪花与小像，中间夹着一圈明黄、橙色的暖色环。"
                            + "唱片转起来，就像艾莎的冰雪魔法从盘心一圈圈绽开，冷蓝与暖橙形成强烈对比。",
                    "盘面深蓝为主、暗部多，测光点放在亮色同心环或白色雪花上；"
                            + "整圆取景 + 60fps 连续档，冰晶层次会更清楚。"),

            new Item(
                    "狮子王",
                    "The Lion King (Original Motion Picture Soundtrack) · Zoetrope Picture Disc",
                    "2024 · 30 周年 · Walt Disney Records · 33⅓ 转",
                    R.drawable.cover_lionking,
                    "为纪念 1994 年《狮子王》上映 30 周年，Walt Disney Records 于 2024 年 7 月 26 日推出这张"
                            + "Zoetrope 画胶——官方称这是这部奥斯卡最佳原创配乐首次以 zoetrope 形式发行。"
                            + "收录 Elton John 与 Tim Rice 创作的 5 首歌曲、Hans Zimmer 的配乐选段，"
                            + "以及 Elton John 演唱的〈Circle of Life〉〈I Just Can't Wait to Be King〉"
                            + "〈Can You Feel the Love Tonight (End Title)〉等。",
                    "盘面由蓝、紫两色同心圆组成，盘心是红白色「The Lion King 30」周年标志；"
                            + "内圈排满角色小像，外圈是非洲草原的叶片与纹样。"
                            + "转起来时，像荣耀石上的日出一圈圈铺开。",
                    "盘面蓝紫色调偏暗、细纹多，光线要足但避开直射反光；"
                            + "整圆取景，先试 30fps 再试 60fps，挑锁相最顺的那一档。"),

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
