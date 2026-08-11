# 保险柜的故事：什么是 EDC Vault，它为什么重要

上周跟一个做政府项目的朋友聊天，他问了我一个问题，我觉得特别适合拿来开头。

他说他们要给某省税务局和银行做一个数据共享平台。税务局把纳税评级给银行，银行把贷款信息给税务局，两边都用 EDC 连接器对接，看起来挺顺利。直到合规部门的人问了一句：

> "你们那个私钥，放在哪？"

在场的人愣了一下，然后有人说："呃……配置文件里？"

合规的人脸都绿了。

---

## 私钥放进配置文件，就等于没锁门

稍微解释一下背景。

EDC 连接器之间互相信任，靠的是公私钥签名验证。税务局要给银行发数据，得用私钥签名；银行收到数据，拿税务局的公钥验签。这样才能确认数据真的是税务局发的，中间没人动过。

这个逻辑大家都懂。但那个私钥放哪，很多人没细想。

我见过有人直接把私钥写在配置文件里：

```properties
web.http.port=19191
edc.participant.id=tax-bureau
edc.signer.privatekey=MEECA...
```

最后一行就是问题所在。

任何一个能接触到这台机器的人，运维、DBA、甚至是不小心把配置文件提交到 Git 上的同事，都能看到这把私钥。有了它，任何人都能假装自己是税务局，往银行发假数据。

所以 EDC 的做法是：**配置文件里只写一个名字，不写真实内容**。

```properties
edc.transfer.proxy.token.signer.privatekey.alias=private-key
```

告诉连接器"私钥在保险柜里，标签是 private-key"，连接器自己去拿。至于拿到的是什么，配置文件不知道，也不需要知道。

---

## 一个连接器配一个保险柜

还是刚才那个场景，税务局和银行之间要交换数据：

```mermaid
graph LR
    Tax[税务局连接器] <--> |数据交换| Bank[银行连接器]
```

税务局有自己的私钥，银行也有自己的私钥。税务局需要银行的公钥来验签，银行也需要税务局的公钥。

每个连接器都得管一套自己的密钥。不能共用一个保险柜。

所以 EDC 给每个连接器都塞了一个 `Vault` 对象，各管各的：

```mermaid
graph LR
    subgraph 税务局连接器
        V1[Vault]
        V1 --- K1[私钥_税务]
        V1 --- K2[公钥_银行]
        V1 --- K3[数据库密码]
    end

    subgraph 银行连接器
        V2[Vault]
        V2 --- K4[私钥_银行]
        V2 --- K5[公钥_税务]
        V2 --- K6[数据库密码]
    end
```

各自的私钥只能在各自的 Vault 里取，边界很清楚。

---

## Vault 是个接口，不是产品

这里就有意思了。

税务局是政府部门，安全要求高。他们 IT 部门说了，密钥必须走**硬件密码机**，不能放软件里。

而银行已经买了云厂商的密钥管理服务（KMS），不可能为了接一个 EDC 再另搞一套。

如果 EDC 的 Vault 只有一种实现方式，那这两家都没法用。

EDC 的解法很聪明：**Vault 就只定义几个方法，不规定怎么实现**。

```java
public interface Vault {
    VaultResponse resolveSecret(String key);        // 读
    VoidResponse storeSecret(String key, String value);  // 写
    VoidResponse deleteSecret(String key);          // 删
}
```

就这么三个操作。读、写、删。

至于背后是存在内存里、数据库里、还是硬件密码机里，Vault 接口不关心。每个部署环境自己选：

| 环境 | 实现方式 | 原因 |
|------|---------|------|
| 本地调试 | 内存存储 | 简单，跑起来就行 |
| 中小型企业 | 数据库加密表 | 够用，运维成本低 |
| 政务客户 | 国产密码机 | 等保合规、信创要求 |
| 云上客户 | 阿里云/华为云 KMS | 云原生，不用自建 |
| 大型企业 | HashiCorp Vault | 密钥全生命周期管理 |

```mermaid
graph TB
    App[上层应用代码] --> SPI[Vault SPI 接口<br/>resolveSecret / storeSecret / deleteSecret]
    SPI --> Impl1[内存存储<br/>开发测试]
    SPI --> Impl2[数据库加密<br/>企业私有化]
    SPI --> Impl3[国产密码机<br/>政务客户]
    SPI --> Impl4[云 KMS<br/>云上客户]
    SPI --> Impl5[HashiCorp Vault<br/>超大型企业]

    style App fill:#e1f5fe
    style SPI fill:#fff3e0
```

对上层代码来说，不管底下接的是什么，写法完全一样：

```java
String privateKey = vault.resolveSecret("private-key").getContent();
```

这就是写接口的好处：税务局和银行各选各的，上层的数据交换流程一行都不用改。

---

## 保险柜还得上锁

说到这，其实还有一个问题。

税务局连接器的运维团队有五个人。负责日常运维的张三需要能重启服务、看日志。负责安全管理的李四需要管密钥。实习生王五说他是来学习的。

如果张三和王五都能从 Vault 里把私钥读出来，合规的人又要找你了。

所以 Vault 不只是"放秘密的地方"，还得管"谁能动这些秘密"。

这个能力要看底层用什么实现：

- 内存存储：无所谓，开发环境用
- HashiCorp Vault：能配精细的访问策略，张三能读数据库密码，但只有李四能读签名私钥
- 国产密码机：自带硬件安全模块和操作员角色分级

EDC 的 Vault 接口本身不定义权限，但通过底层实现可以获得这个能力。这大概就是面向接口设计的好处，你想要多强的安全，就能接多强的实现。

---

## 所以 Vault 到底是什么

```mermaid
graph TB
    subgraph 可信数据空间 [Trusted Data Space]
        direction TB

        subgraph Tax [税务局连接器]
            direction LR
            CP1[控制平面] --> V1[Vault]
            V1 --- SK1[private-key<br/>签名私钥]
            V1 --- DP1[db-password<br/>数据库密码]
        end

        subgraph Bank [银行连接器]
            direction LR
            CP2[控制平面] --> V2[Vault]
            V2 --- PK1[tax-public<br/>验签公钥]
            V2 --- SK2[bank-key<br/>银行私钥]
        end

        Tax <--> |DSP 协议| Bank
    end

    style 可信数据空间 fill:#f3e5f5,stroke:#7b1fa2
    style Tax fill:#e3f2fd,stroke:#1565c0
    style Bank fill:#e3f2fd,stroke:#1565c0
```

回头看开头那个问题："私钥放在哪？"

没有 Vault 的时候，答案是"配置文件里"，这是把门敞开让人进。有了 Vault，答案是"保险柜里，而且每个连接器都有自己的保险柜，用什么锁你自己选"。

正在做 EDC 二次开发的朋友，我的建议是：**前期不用在 Vault 上花太多精力**。EDC 自带的 InMemoryVault 足够你跑通整个数据流程。等到真要交付给客户了，再根据客户的合规要求选一个合适的实现接上去。

毕竟知道保险柜在哪，比先纠结买什么牌子的保险柜更重要。
