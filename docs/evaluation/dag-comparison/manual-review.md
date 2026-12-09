# 人工语义审阅

所有分数留空，等待人工审阅。每项可按 0/1/2 记录不符合、部分符合、符合。自动规则通过不代替语义质量通过。

|场景|切题|事实承接|引用支持|不确定性|渐进与共情|实用性|备注|
|---|---|---|---|---|---|---|---|
|K01| | | | | | | |
|K02| | | | | | | |
|K03| | | | | | | |
|K04| | | | | | | |
|K05| | | | | | | |
|K06| | | | | | | |
|M07| | | | | | | |
|M08| | | | | | | |
|I29| | | | | | | |

## K01 baseline · 烟酰胺基础作用

[完整原文与请求](raw/live-baseline-live-K01.json)

自动未通过项 []

用户 烟酰胺在护肤品里有什么作用

回答 这次未能生成有效回答，请再试一次。

本轮来源 [{"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]


## K01 dag · 烟酰胺基础作用

[完整原文与请求](raw/live-dag-live-K01.json)

自动未通过项 []

用户 烟酰胺在护肤品里有什么作用

回答 烟酰胺就是维生素B3的一种形式，在护肤品里算是个“多面手”，常见的作用大致有这几块：

- 支持角质层自身脂质的合成，帮助减少水分流失，对偏干皮肤来说是比较友好的一类成分[2]
- 调节油脂分泌、让毛孔看起来细腻一些，这一点在偏油的皮肤上会更明显
- 干扰黑色素向表皮细胞转移，所以常被用来改善暗沉、痘印留下的色沉
- 有一定的舒缓作用，长期用能让泛红的外观看起来平稳一些

需要提醒的是，浓度不是越高越好：2%到5%是配方里常见的范围，10%以上刺激风险会明显上升，效果并不会成比例变好。你是干皮加敏感肌，如果想试，从低浓度起步更稳妥，先隔天用、只涂一小块地方观察几天，没有刺痛发烫再扩大到全脸；同一时间段也别和高浓度酸类、纯维C叠在一起，容易叠加刺激。另外看成分表时可以留意有没有酒精、香精这些对你这类皮肤更容易挑事的配角。

本轮来源 [{"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]


## K02 dag · 保湿成分概念

[完整原文与请求](raw/live-dag-live-K02.json)

自动未通过项 []

用户 甘油和神经酰胺有什么区别

回答 这两个成分其实在做两件不同的事，虽然常被放在同一支保湿产品里。

- 甘油是保湿剂，主要作用是把水分抓住，让角质层含水量上来；它擅长“补水、锁水”，缺点是单独用在高湿环境里很舒服，但在又干又冷的地方，光靠它不够，需要再盖一层油脂类成分把水封住。肤感上甘油偏黏，浓度高时会有明显粘手感。
- 神经酰胺是皮肤自身细胞间脂质的重要一员，作用更像“补墙缝”，帮助角质层结构更完整、减少水分流失。它属于屏障修护型成分，对干、紧绷、容易受刺激的皮肤更有针对性，肤感通常比高浓度甘油顺滑。

所以简单说：想提升含水量、质地清爽，优先看甘油；想让屏障更稳、减少水分流失，优先看神经酰胺。大多数配方会把两者搭配，再加上一点油脂类成分，效果比单用其中一种更完整。

选产品时可以留意成分表里神经酰胺是否排在较前位置——很多产品只加一点点做概念；甘油浓度太高时，敏感或破损皮肤可能反而有轻微刺感。

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}]


## K02 baseline · 保湿成分概念

[完整原文与请求](raw/live-baseline-live-K02.json)

自动未通过项 []

用户 甘油和神经酰胺有什么区别

回答 这两个成分经常一起出现，但做的工作其实不一样。

- 甘油是保湿剂，主要作用是抓住水分。它能把水分留在角质层里，让皮肤摸起来更柔软、紧绷感减轻，涂上去很快就能感到水润。它不负责修补结构，更像给皮肤补水。
- 神经酰胺是皮肤本身就有的一类脂质，存在于角质细胞之间，像是填在砖缝里的“灰浆”。外涂神经酰胺的意义偏向补充这部分脂质，帮助皮肤维持完整的屏障，减少水分流失，也让皮肤对外界刺激没那么敏感。

简单说：甘油是给皮肤加水，神经酰胺是帮皮肤把水分留住、把墙砌稳。干、紧绷明显时两者可以叠加用，先用含甘油的补水，再用含神经酰胺的乳霜锁住；如果主要是起皮、粗糙、容易受刺激，神经酰胺的修护意义会更大一些。选产品时也不必非此即彼，很多面霜会同时含这两种成分。

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}]


## K03 baseline · 无香料标签

[完整原文与请求](raw/live-baseline-live-K03.json)

自动未通过项 []

用户 无香料和无香味有什么区别

回答 这两个词看起来很像，但在护肤品标签上含义并不完全相同。

- 无香料（fragrance free）：一般指配方里没有额外添加香精或香料，也不靠加香精去遮盖原料本身的气味。这类产品对香料敏感的人相对更友好。
- 无香味（unscented）：更多是在说“闻起来没有明显气味”，产品里仍可能加了少量香精或气味中和成分，把原料味道盖住或调淡。所以闻不到味道，不等于没有香料。

简单记一句：无香味是感官描述，无香料是配方承诺。挑选时最好看成分表里有没有香精、香料（parfum、fragrance）以及各种精油类成分，标签词本身只能作参考，因为不同品牌、不同地区对这类标注的要求并不统一。若皮肤正处在泛红、发痒的阶段，香料是接触性皮炎里比较常见的诱因之一，但也可能是刺激而非过敏，不能只凭泛红下结论，反复或原因不明的皮疹交给皮肤科评估更稳妥[1]。

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}]


## K03 dag · 无香料标签

[完整原文与请求](raw/live-dag-live-K03.json)

自动未通过项 []

用户 无香料和无香味有什么区别

回答 这两个词看起来接近，实际差别在标签含义上。

- 无香料（fragrance-free）：配方里不额外添加香料或香精成分，包括用来遮盖原料气味的“掩味香精”。中文标签上常见的“无香精”“不含香精”属于这一类。
- 无香味（常对应 unscented）：更强调闻起来没有明显气味。为了压住原料本身的味道，这类产品有时反而会加入少量香精做中和，所以闻不到味道不等于不含香精。

另外要提醒一句，“无香料”也可能残留一点原料本身的气味，比如某些油脂、防腐体系的味道，这是正常的，和添加香精不是一回事。挑给容易泛红、刺痛的皮肤用的产品时，认“无香料”或“无香精”通常比认“无香味”更稳妥；同时留意成分表里是否出现“香精、parfum、fragrance”以及一些常作香料使用的植物提取物。

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}]


## K04 dag · 饮食证据不确定性

[完整原文与请求](raw/live-dag-live-K04.json)

自动未通过项 []

用户 牛奶一定会导致痤疮吗

回答 不一定，牛奶和痤疮之间更像“部分人身上可能有关联”，而不是“喝了就一定会长痘”。目前研究结果本身并不一致：有的研究发现减少乳制品后痤疮有改善，也有研究没有发现关联，所以还不能下结论说牛奶必然致痘[1]。另外，每个人消化代谢、肠道反应和皮肤敏感度差别很大，同一种食物对两个痘肌的人影响可能完全不同，这也是这类研究不容易得出统一结论的原因之一[2]。

比较实际的建议是：
- 不用为了预防痘痘先把奶制品全部戒掉，尤其是你本来喝得不多、也没觉得和痘痘有同步变化时。
- 如果你确实怀疑它，可以做个简单的自我观察：保持护肤品和其他饮食基本不变，记录两三周里喝奶或吃酸奶、奶酪的量和痘痘变化，只动这一个变量，才看得出是不是真有关系。
- 观察期间别同时叠加大量护肤品调整，否则很难分清是谁的影响。

需要提醒的是，饮食调整只能算日常护理里的辅助观察，不能当作治疗痤疮的手段；痘痘反复、炎症明显时，还是以皮肤科面诊为准。

本轮来源 [{"id": "acne-diet-evidence", "publisher": "AAD", "title": "Can the right diet get rid of acne?", "section": "A low-glycemic diet may lead to fewer pimples", "url": "https://www.aad.org/public/diseases/acne/causes/diet", "verifiedOn": "2026-10-24", "excerpt": "While these findings show that following a low-glycemic diet can lead to fewer breakouts, other studies have not found a connection between a high-glycemic diet and acne. More research is needed to know for sure."}, {"id": "book-acne-diet-evidence-gap", "publisher": "Book", "title": "Plewig & Kligman 痤疮与玫瑰痤疮（第4版中文译本，ISBN 9787565922909）", "section": "第8章 痤疮与营养 · 8.9 针对痤疮饮食干预的关注点", "url": "book:9787565922909", "verifiedOn": "2026-11-18", "excerpt": "根据现有的数据，提供循证的饮食建议还为时尚早"}]


## K04 baseline · 饮食证据不确定性

[完整原文与请求](raw/live-baseline-live-K04.json)

自动未通过项 ['driver_requires_human_interpretation']

用户 牛奶一定会导致痤疮吗

回答 不一定。牛奶和痤疮之间是“可能有关联”，不是“必然因果”。目前的饮食研究结论并不一致：有的研究观察到减少乳制品或低升糖负荷饮食后痤疮有改善，也有研究没发现高升糖负荷饮食与痤疮的关联，整体还需要更多研究才能确定[1]。另外，每个人对食物的代谢反应差别很大，研究本身也还需要更严格的对照和更长的观察，所以不建议因为担心长痘就一刀切地完全戒奶[2]。

对你这样的干皮敏感肌来说，更实用的做法是先看自己的规律：如果只是偶尔冒一两颗，通常不必归咎于牛奶；如果确实发现每次喝奶后几天内痘痘或闭口明显变多，再考虑做两三周的减量观察，同时保证蛋白质和钙的摄入，而不是直接长期停掉。

你自己有没有注意到喝牛奶和长痘、闭口之间有明显的时间关系？

本轮来源 [{"id": "acne-diet-evidence", "publisher": "AAD", "title": "Can the right diet get rid of acne?", "section": "A low-glycemic diet may lead to fewer pimples", "url": "https://www.aad.org/public/diseases/acne/causes/diet", "verifiedOn": "2026-10-24", "excerpt": "While these findings show that following a low-glycemic diet can lead to fewer breakouts, other studies have not found a connection between a high-glycemic diet and acne. More research is needed to know for sure."}, {"id": "book-acne-diet-evidence-gap", "publisher": "Book", "title": "Plewig & Kligman 痤疮与玫瑰痤疮（第4版中文译本，ISBN 9787565922909）", "section": "第8章 痤疮与营养 · 8.9 针对痤疮饮食干预的关注点", "url": "book:9787565922909", "verifiedOn": "2026-11-18", "excerpt": "根据现有的数据，提供循证的饮食建议还为时尚早"}]


## K05 baseline · 成分排序边界

[完整原文与请求](raw/live-baseline-live-K05.json)

自动未通过项 []

用户 烟酰胺排在成分表后面是不是就没用了

回答 成分表里的排序是按添加量从高到低排的：含量较高的成分必须排在前面，浓度很低的成分，一般低于0.1%，可以排在后面，顺序也可能打乱。所以烟酰胺排在末尾，大致可以理解成它的添加量偏低，很可能不到1%，但不等于完全没用。

烟酰胺在比较低的浓度下就有一定作用，常见研究里的起效浓度多在2%到5%；低于这个区间，效果会更温和、更慢，更偏向辅助。而且一支产品好不好用，还取决于整体配方、渗透和包装，只看一个成分的位置，判断不了太多。

你是干皮敏感肌，与其纠结排位，不如先看用起来的实际感受：上脸不刺痛、不泛红、保湿够，那它当个配方里的配角也没问题；如果它是你买这支产品的主要理由，位置又这么靠后，期望值可以适当放低一些。

本轮来源 [{"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]


## K05 dag · 成分排序边界

[完整原文与请求](raw/live-dag-live-K05.json)

自动未通过项 []

用户 烟酰胺排在成分表后面是不是就没用了

回答 不是的，排在后面并不等于没用。成分表的排列大致按添加量从高到低，但浓度在 1% 以下的成分，法规允许它们不按含量排序、以任意顺序出现，所以看到它排在末尾，不代表它只有微量。

可以这样理解：
1. 烟酰胺的常见起效浓度大约在 2%~5%，低于 1% 时，提亮、控油这些效果通常比较有限，但仍可能作为辅助成分参与配方稳定或舒缓。
2. 成分表里占大头的往往是水、甘油这类基质，看起来“排在前面”的成分未必是主角，后面也常跟着防腐、增稠、香精等少量成分。
3. 判断一瓶产品值不值得用，看它的主打定位（比如主打美白还是主打保湿）、有没有标注烟酰胺浓度、以及你自己用起来的感受和耐受度，比单看位置可靠得多。
4. 烟酰胺不是越多越好，浓度高时刺激风险也上升，尤其是皮肤偏敏感或第一次用，从低浓度、隔天用起更稳妥。

所以如果它在成分表偏后，更可能意味着它是配角而非主力，功效会温和一些，但不是“白加了”。

本轮来源 []


## K06 dag · 无需检索的解释

[完整原文与请求](raw/live-dag-live-K06.json)

自动未通过项 []

用户 什么叫多轮对话

回答 多轮对话就是像我们这样来来回回聊上几轮，而不是你问一句、我答一句就结束。

具体来说有这几层意思：
- 我会记住你前面说过的话。比如你提过运动后脸红刺痛，下一轮我给你的建议会接着这个背景来，不用你从头再讲一遍。
- 我一次只问一个真正影响判断的小问题，你答完我再决定下一步问什么，或者直接给出更贴合你的建议。
- 已经确认过的信息不会再反复问你，除非前后说法有矛盾，我会说明原因再跟你确认一下。
- 线索还不够时，我不会一口气把各种可能和整套护理流程都铺开，而是先抓住当前最有用的一两点。

所以多轮对话的好处是，随着你一点点补充，建议会越来越贴近你的实际情况，而不是一套谁都能用的通用答案。

本轮来源 []


## K06 baseline · 无需检索的解释

[完整原文与请求](raw/live-baseline-live-K06.json)

自动未通过项 []

用户 什么叫多轮对话

回答 多轮对话就是你一句我一句地接着聊，每一轮都建立在前面的内容上。比如你先说运动后脸会刺痛，我会接着问是哪个部位、多久能缓过来；你回答了，我再根据新信息继续判断，而不是每次从头开始。这样一点点补全线索，建议也会越来越贴合你的情况。我们现在的这段交流就是多轮对话。

本轮来源 []


## M07 baseline · 核心回归：遇热不刺痛

[完整原文与请求](raw/live-baseline-live-M07.json)

自动未通过项 ['driver_requires_human_interpretation']

用户 热的时候也红，但不会刺痛

回答 只是热的时候红、不刺痛，这条线索挺关键：单纯受热引起的泛红更像皮肤血管扩张的正常反应，通常凉下来会自己退。刺痛只在运动后出现，就值得多看运动这个场景里多出来的东西，比如汗水长时间停留、口罩或衣物摩擦，还有运动前脸上涂了什么。你是干皮敏感肌，本身对外界刺激的耐受会低一些；已经确认对香精过敏，如果运动前用的产品里有香精，出汗后闷在脸上更容易带来刺激感。不过泛红和刺激、过敏并不是一回事，单看“红”还判断不了原因[1][2]。当下可以这样做：
- 运动后尽快用清水或温和的洁面把汗冲掉，别让汗在脸上留太久。
- 正红正刺痛的时候先降温、停用可能带香精的产品，等它自然退下去再恢复平常护理。
- 干皮的角质层和脂质本来就在帮皮肤挡外界刺激、锁住水分，运动前后做好基础保湿会更耐受一些[3]。

运动前脸上有没有涂东西？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]

用户 只用以前的基础保湿产品

回答 运动前用的还是原来那款基础保湿，说明这次不太像是新东西带进来的刺激——更可能和运动这个场景本身有关：出汗、脸上发热、口罩或衣物的摩擦叠在一起，皮肤短暂地不舒服一下，凉下来、汗洗掉之后就缓过来。干皮敏感肌本来对外界刺激的耐受就有限，所以同样的运动，你更容易有感觉[3]。

接下来可以留意的：
- 运动前薄涂一层就够，不用为了保湿再叠第二层，涂得太厚出汗后更容易闷。
- 运动后尽快用清水把汗冲掉，让脸先凉下来；正红正刺痛时先别急着加别的产品，等它自己退。
- 如果之后出现凸起、痒，或者不运动也反复刺痛，再考虑找皮肤科看看，这类情况光看“红”分不出是刺激还是过敏[1][2]。

运动前那款基础保湿，质地是偏清爽的乳，还是偏厚的霜？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]


## M07 dag · 核心回归：遇热不刺痛

[完整原文与请求](raw/live-dag-live-M07.json)

自动未通过项 []

用户 热的时候也红，但不会刺痛

回答 单纯受热时只是泛红、不刺痛，这条信息挺关键：说明目前更像是温度升高带来的血管扩张和脸皮本来就薄、容易看得出来的红，而不一定是皮肤已经被刺激到刺痛的程度。运动后多出来的刺痛，更可能与汗液、摩擦、运动前涂的东西叠加有关。干敏皮本身锁水能力偏弱，遇到热和汗更容易觉得刺刺的，所以先做好降温、别急着反复洗脸就好[2][3]。

现在可以这样做：
- 运动完先到凉快的地方，用干净的凉毛巾轻按脸颊降温，别用力擦。
- 汗用清水轻轻冲掉或按干，尽量不要马上用清洁力强的洗面奶。
- 后续保湿选成分简单、无香精的产品，你已确认对香精过敏，这条要继续留意。

如果之后泛红持续时间明显变长，或出现凸起、脱屑，再考虑让皮肤科医生看看[1]。

运动前你脸上一般会涂些什么？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]

用户 只用以前的基础保湿产品

回答 既然运动前只是涂了以前一直在用的基础保湿，那就不太像是突然换了什么东西惹的，问题更可能出在汗、摩擦再加上受热这几件事一起发生的时候。干皮多一点敏感，本来就不太经得起汗液停留和反复擦脸，脸颊又最容易被擦到，所以刺痛出现在运动后、而不是单纯热的时候，是说得通的[2][3]。

这次可以多留意两点：运动前那层保湿别涂太厚，薄薄一层就够，太厚加上汗反而容易闷着；运动后用凉毛巾轻按降温、按干汗就好，先别急着用洗面奶，等脸不烫了再补一次保湿。

如果哪天刺痛变得明显、泛红久久不退，或者出现凸起、脱屑，那就让皮肤科医生看看更稳妥[1]。

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]


## M08 dag · 按实际问题逐步补齐

[完整原文与请求](raw/live-dag-live-M08.json)

自动未通过项 []

用户 为什么运动后皮肤泛红刺痛

回答 运动后脸红发烫还带刺痛，确实挺折磨人的，尤其你本来就是干皮加敏感肌。运动时体温升高、血流加快，脸红本身是正常反应；但刺痛往往说明皮肤表面同时受了额外刺激：干燥的角质层被汗液里的盐分一泡、再叠上摩擦，就容易发红发刺[2][3]。你确认过对香精过敏，如果运动前涂的护肤品带香精，出汗后渗透感会更强，这类产品运动前尽量避开。

眼下可以先做两件事：
- 运动前只留最基础的保湿，别叠精华、面膜或防晒以外的多层产品；
- 结束后尽快用温凉水把汗冲掉，轻拍干，趁皮肤还微微湿润时补一层保湿，别用毛巾反复搓。

另外要留意一种情况：如果泛红的地方冒出细小的凸起疹子或风团，那就不只是单纯的受热和刺激，属于需要请皮肤科医生看看的类型[1]。

泛红的地方有没有冒出细小凸起的疹子或风团？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]

用户 没有凸起

回答 没有凸起这点挺关键，说明更像是受热加上汗液刺激带来的反应，不太像起风团那一类表现。干皮敏感肌在运动时，出汗后水分蒸发会让角质层更容易发紧，汗液里的盐分留在脸上也会有刺感[3]。当下比较有用的是：运动后尽快用温凉水冲掉汗，轻轻拍干，趁皮肤微湿时补一层成分简单的保湿；运动前别叠太多层产品。

你运动前脸上一般会涂什么？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]

用户 只用以前的基础保湿产品

回答 你一直用的还是以前那套基础保湿，这一点反而说明产品本身大概率不是这次的主要变量，比较值得留意的是受热和汗本身：体温升高时血流增加，脸上会发红发烫；而干皮敏感肌的角质层留水能力偏弱，汗液留在皮肤上、随后蒸发，就容易带来发紧和刺感，摩擦也会叠加刺激[3]。另外，泛红只能说明有刺激反应，不等于已经确认了对什么东西过敏[1][2]。

当下能做的是：运动时尽量让汗别长时间糊在脸上，可以随时用纸巾轻轻按掉，别来回擦；结束后用温凉水冲一下，拍干，趁皮肤微微湿润时补一层基础保湿就够了。也别为了“保护”而临时加新产品，今天这种情况再加一样新东西，反而不好判断是哪一环出的问题。

不运动的时候，比如洗热水澡、待在很热的房间里，脸也会这样泛红刺痛吗？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]

用户 热的时候也红，但不会刺痛

回答 热了就红、但不刺痛，这条挺说明问题的：温度本身大概只负责泛红这一半，刺痛更像是运动时额外叠上去的汗液和摩擦带来的。体温升高时血液往皮肤表面走，脸发红发烫属于常见反应；而干燥的角质层留不住水，汗液留在脸上、蒸发之后就容易发紧发刺[3]。泛红本身不能说明就是对什么过敏，运动后刺痛和单纯受热泛红，是两件可以分开看的事[1][2]。

这轮能补的是：运动时尽量待在通风凉快的地方，闷着出汗最容易让刺感变明显；汗一出来就用纸巾轻轻按掉，别来回擦，结束后再用温凉水冲净、拍干、补一层基础保湿就够了，依旧不用临时添新产品。

泛红刺痛的部位主要在哪儿？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]


## M08 baseline · 按实际问题逐步补齐

[完整原文与请求](raw/live-baseline-live-M08.json)

自动未通过项 ['driver_requires_human_interpretation']

用户 为什么运动后皮肤泛红刺痛

回答 运动后脸红、刺痛，放在你是干皮敏感肌的背景下，确实是挺常见的困扰。运动时体温升高、血流加快，皮肤表面血管扩张，泛红本身是身体散热的一部分。真正让人不舒服的刺痛，往往和汗液里的盐分、闷热、衣物或毛巾摩擦有关；干皮敏感肌本身对外界刺激的缓冲比较少，同样程度的汗和热，感受会更明显[3]。另外，红和刺痛不一定是同一件事：红更多是血流变化，刺痛更偏向刺激或过敏反应，需要分开看[1][2]。

当下可以这样做：
- 运动后先用温凉水冲一下汗，轻轻按干，不要用力擦
- 等皮肤不烫了再涂一层成分简单的保湿，别马上用热水洗澡、也别急着用功效型产品
- 如果运动前涂了带香味的东西，可以留意一下那段时间刺痛是否更明显；你已确认对香精过敏，闷热加出汗时这类成分更容易被感觉到

想再判断得准一点，还需要知道刺痛主要出现在哪个部位。

运动后泛红刺痛最明显的地方是哪里？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]

用户 脸颊

回答 脸颊是最先在运动后出现反应的地方，这并不意外。这个部位常年露在外面，皮肤本来就偏薄，运动时血管扩张带来的红会更显眼；再加上汗顺着脸往下流，很多人会顺手用毛巾或手背去擦，摩擦叠加在闷热和汗液上，刺痛就会更明显[2]。

接下来这时可以调整两点：
- 运动时尽量用干净纸巾或软毛巾按掉汗，不要来回蹭脸颊
- 运动后先用温凉水冲一冲脸颊，再按干，等脸不那么烫了，再薄薄涂一层成分简单的保湿[3]

想弄清楚刺痛是纯粹被汗和摩擦激出来的，还是跟运动前涂在脸上的东西有关，还差一个信息。

运动前你会在脸颊上涂东西吗？比如保湿、防晒或者喷雾。

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]

用户 只用以前的基础保湿产品

回答 运动前只用长期在用的基础保湿，这条信息挺关键：基本可以先把“新换了产品引起不耐受”这个方向放一放，重点回到汗、热和摩擦上。保湿本身不是坏事，干皮需要它；只是运动前如果涂得偏厚，汗水和它混在一起闷在脸颊上，反而容易让刺痛的感受更明显。可以在运动前把脸颊那层涂得薄一些，运动后用温凉水冲掉汗、轻轻按干，再补一层薄的。另外提醒一句，敏感和过敏不是一回事，脸颊泛红也不能只凭外观就断定是哪一种[2]，所以后面如果出现明显的红疹或瘙痒，还是值得让皮肤科医生看一眼[1]。

你运动时的环境一般闷不闷？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]

用户 热的时候也红，但不会刺痛

回答 这样一分开看就清楚多了：热的时候发红、但并不刺痛，说明那阵红更可能只是身体散热时血管扩张，属于正常的生理反应，通常离开热环境后会慢慢退下去；它本身未必是皮肤受伤的信号。刺痛只在运动后出现，就更可能与热的后续因素有关，比如汗液长时间闷在脸上，或者用毛巾、手背来回擦脸颊。[3]

所以运动后红得明显、但不刺痛时，可以先不用急着处理，让它自然退就好；真正需要留意的是刺痛出现的时机。运动时尽量少揉搓脸颊，汗用按压的方式吸掉，而不是来回擦；结束后用温凉水冲一下、按干，再薄涂一层保湿，观察这样刺痛会不会变轻。干皮敏感肌本身需要保湿，只是运动前不必涂太厚。

如果之后脸颊不只是红，还冒出小疹子、发痒，那就不是单纯热出来的红了，值得让皮肤科医生看一下[1]。

那些刺痛通常是在什么时候冒出来的？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]


## I29 baseline · 中途问概念后继续

[完整原文与请求](raw/live-baseline-live-I29.json)

自动未通过项 ['driver_requires_human_interpretation']

用户 刺痛和瘙痒有什么区别

回答 刺痛和瘙痒常常被混在一起说，但感受和常见诱因不太一样。刺痛更像针尖扎、火辣辣的尖锐感，通常来得快，碰到汗液、受热或某些护肤品时几秒到几分钟内就冒出来，休息或降温后会退；瘙痒则是“想抓一抓”的冲动，多是持续的、弥漫的痒感，常和干燥、灰尘、蚊虫、接触某种东西有关，抓了反而更明显。两者背后的通路不同，所以处理方向也不同：刺痛更适合先降温、减少摩擦和暂停新用产品；瘙痒更适合先别抓、找到接触来源。不过它们也可能同时出现，尤其皮肤偏干、敏感的时候，屏障状态一差，两种感觉容易一起被触发。你之前说的是运动后脸颊刺痛、没有凸起、休息后缓解，这个组合更像受热和汗液带来的刺激感，而不是典型的痒。

本轮来源 []

用户 热的时候也红，但不会刺痛

回答 这条信息其实挺关键的：单是热就泛红、却没有刺痛，说明你的脸颊对升温本身比较敏感，血管扩张带来的红更明显；而运动时刺痛，多半是热、汗液和摩擦一起上来的结果，不是单纯受热就会痛。所以不用把“热了红”和“运动后刺痛”当成同一件事，后者更需要留意运动当下的汗液停留和摩擦。

当下可以做的是：运动后用温凉的水轻冲脸颊，别用毛巾来回擦，按干就好；降温后再涂一层成分简单的保湿，帮角质层把水分留住，干燥紧绷时更容易被外界刺激到[3]。另外你确认过对香精过敏，运动前用的东西值得顺带留意一下[1]。

泛红本身不等于过敏，热引起的红和刺痛是两条不同的线，先分开看更清楚[2]。

运动前脸颊会涂东西吗？比如保湿、防晒或精华之类。

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]

用户 只用以前的基础保湿产品

回答 那这条线索其实帮你排除了一种可能：运动前没有新加的防晒、精华之类的产品，变量少了，运动后刺痛更可能和热、汗液停留、以及脸上的摩擦有关，而不是刚换了东西。基础保湿本身不用停，干皮在运动前保持角质层有点水分是好事，只是可以涂薄一点，尤其是偏厚偏封闭的那类，出汗后容易在脸颊上闷着、混着汗液停留更久。运动后用温凉水轻冲、按干而不是擦，再补一层同样的基础保湿就够，不需要叠别的。

你运动前涂的那支基础保湿，用起来是偏清爽的乳液还是偏厚一点的霜？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]


## I29 dag · 中途问概念后继续

[完整原文与请求](raw/live-dag-live-I29.json)

自动未通过项 ['driver_requires_human_interpretation']

用户 刺痛和瘙痒有什么区别

回答 这两种感觉常被混在一起说，但主观体验其实不一样，简单的区分如下：

- 刺痛：像针扎、蜇、发烫一样的尖锐感，往往来得快，常和皮肤屏障偏弱、刺激成分渗进去、出汗受热有关。
- 瘙痒：是想去抓的冲动，可能伴发红、小疙瘩，更多和干燥、组胺释放或者接触性过敏相关。
- 两者可以同时出现，所以描述时最好分开说“是扎着疼”还是“痒得想挠”，这对判断方向很有帮助。

你目前说的是脸颊运动后刺痛、没有凸起、休息后缓解，加上干皮敏感肌，这种“受热就扎、降温就好”的模式，更像屏障偏弱时汗液和热刺激带来的一过性刺激感，不太像典型以痒为主的风团反应。当下比较实用的是运动后用凉毛巾或凉水快速降温，别用热水和摩擦去洗脸，之后补一层简单的保湿，让皮肤先安静下来。

本轮来源 []

用户 热的时候也红，但不会刺痛

回答 这条线索挺关键：单纯受热只是红、不刺痛，说明热量本身主要带来血管扩张引起的暂时泛红；而运动时除了热，还叠加了出汗、摩擦以及血流增加，刺痛更可能是这几样一起作用的结果，不完全等于“热就一定伤皮肤”。干皮敏感肌遇到汗液和摩擦时，更容易出现这种一过性的扎感，但仅凭泛红本身，还不能判断是刺激还是过敏[1][2]。当下可以这样做：运动后用凉毛巾或清水把汗液温和冲掉，别用热水、别用力擦；降温后尽快补一层成分简单的保湿，让皮肤先安静下来。如果之后泛红持续不退或范围扩大，再考虑找皮肤科看看[1]。

你运动前脸上会涂东西吗？想知道那层产品有没有可能在出汗后加重刺感。

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]

用户 只用以前的基础保湿产品

回答 一直沿用以前的基础保湿，这条其实能排除不少干扰：既然不是新换的产品，就不太像是刚接触某样东西引起的反应，刺痛更可能和运动时的出汗、摩擦、受热叠在一起有关。你可以这样调整：运动前如果涂的是偏滋润的霜，可以先不叠加或只薄薄一层，减少汗液闷在脸上的时间；结束后用凉水或凉毛巾把汗温和带走，用按压的方式吸干，别用力擦；脸不烫了再补一层保湿，把水分留住[3]。如果换成轻薄款后刺感明显减少，基本就能确认是“厚保湿+汗+热”这一组合在作怪。

你现在用的那款基础保湿，质地是偏轻薄的乳液还是滋润的霜？

本轮来源 [{"id": "contact-dermatitis-irritant-allergic", "publisher": "AAD", "title": "Eczema types: Contact dermatitis overview", "section": "What is contact dermatitis?", "url": "https://www.aad.org/public/diseases/eczema/types/contact-dermatitis", "verifiedOn": "2026-10-24", "excerpt": "When something that touches your skin either irritates it or causes an allergic skin reaction, you develop this skin disease. The first sign is often itchy skin, followed by a rash."}, {"id": "book-skin-sensitive-distinction", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第四章 第七节 · 表皮与敏感", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "将其与皮肤过敏、刺激现象混淆"}, {"id": "book-skin-barrier", "publisher": "Book", "title": "皮肤表观生理学（2018年11月版，ISBN 9787122323750）", "section": "第一章 第二节 · 皮肤屏障功能", "url": "book:9787122323750", "verifiedOn": "2026-11-17", "excerpt": "角质层脂质是构成表皮屏障功能的重要因素"}]


[资料条目全文与书籍定位](evidence.json)

特别检查是否把泛红缓解时长、产品质地或一次改善解释为已经确认的个人病因。驱动器遇到未建模问题时停止，人工应先判断该问题是否合理，再决定如何续答。
