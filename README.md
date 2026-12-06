# PrayTeamViewAPI

[PrayTeamView](https://github.com/PrayMC/PrayTeamView) 모드의 팀원 위치와 랠리 지점을 보내주는 서버측 API 플러그인입니다.

서버의 `plugins` 폴더에 넣어 두면 다른 플러그인들이 함께 사용하며, **Paper 1.20.1 이상 · Java 17 이상**을 지원합니다.

## 기능 소개

**팀원 마커 보내기**

플레이어에게 팀원들의 위치·색상·이름을 보내면, 모드가 팀원 머리 위 마커와 화면 위쪽 방향 표시줄을 그립니다.

**랠리 지점 보내기**

좌표·색상·이름을 한 번 보내면 모드가 그 지점을 표시합니다. 지우거나 월드가 바뀔 때까지 유지됩니다.

## API가 알아서 하는 일

- 모드와의 채널 등록, 핸드셰이크, 프로토콜 버전 확인
- 모드를 설치하지 않은 플레이어에게는 아무것도 보내지 않기
- 다른 월드에 있는 팀원 제외, 한 번에 30명까지만 전송
- 월드를 옮기면 이전 월드의 마커와 랠리 지점 지우기
- 여러 플러그인이 보낸 마커를 하나로 합쳐 전송
- 플레이어가 나가면 상태 정리

## API를 추가할 플러그인이 해야하는 일

- 누구를 보여줄지 정하기 (팀 구성, 유저 설정 등)
- 특정 플레이어 제외하기 — 전송하지 말아야할 플레이어의 위치를 전송할 수 있습니다.
- 마커를 주기적으로 다시 보내기 — 모드는 3초간 갱신이 없으면 마커를 지웁니다 (20틱마다 권장)

## 설치

**서버**

`PrayTeamViewAPI-1.0.0.jar` 를 서버의 `plugins` 폴더에 넣습니다.

**API를 사용할 플러그인**

1. 이 폴더에서 로컬 Maven 저장소에 설치합니다.

   ```bash
   ./gradlew publishToMavenLocal
   ```

2. 플러그인의 `build.gradle.kts` 에 추가합니다. 서버에 이미 올라가 있으므로 jar 에 포함하지 않습니다.

   ```kotlin
   repositories {
       mavenLocal()
   }

   dependencies {
       compileOnly("me.praymc:PrayTeamViewAPI:1.0.0")
   }
   ```

3. 플러그인의 `plugin.yml` 에 의존성을 적습니다.

   ```yaml
   depend: [PrayTeamViewAPI]
   ```

## 사용법

```java
PrayTeamViewAPI teamView = PrayTeamViewAPI.get();
```

모드가 준비됐다는 신호는 이벤트로 옵니다.

```java
@EventHandler
public void onTeamViewHello(TeamViewHelloEvent event) {
    // 모드가 팀뷰 준비를 마쳤을 때 — 첫 마커를 보낸다
}

@EventHandler
public void onRallyHello(RallyHelloEvent event) {
    // 모드가 랠리 지점을 물어볼 때 (접속·월드 전환마다) — 현재 랠리 지점을 보낸다
}
```

**팀원 마커**

```java
// 20틱마다 다시 호출한다
teamView.sendSnapshot(plugin, viewer, List.of(
        new PrayTeamViewAPI.Member(mate.getUniqueId(), 0xFF55FF55, mate.getLocation(), mate.getName())));

// 팀 탈퇴 등으로 마커를 바로 지울 때
teamView.clearSnapshot(plugin, viewer);
```

**랠리 지점**

```java
teamView.sendRally(player, location, 0xFFFF5555, "Rally");
teamView.clearRally(player);
```

모든 메서드는 서버 메인 스레드에서 호출해야 합니다.

| 메서드 | 설명 |
|---|---|
| `sendSnapshot(plugin, viewer, members)` | 뷰어에게 보이는 내 플러그인의 마커 전체를 교체 |
| `clearSnapshot(plugin, viewer)` | 뷰어에게 보이는 내 플러그인의 마커를 지움 |
| `sendRally(player, location, argb, name)` | 랠리 지점을 표시 (다른 월드의 좌표면 지움) |
| `clearRally(player)` | 랠리 지점을 지움 |
| `hasTeamView(player)` | 모드가 팀뷰 핸드셰이크를 마쳤는지 |
| `hasRally(player)` | 모드가 랠리 지점을 요청했는지 |

`Member` 의 `location` 을 `null` 로 주면 위치 없이, `name` 을 `null` 로 주면 이름 없이 전송됩니다.

여러 플러그인이 함께 쓸 때, 마커는 플러그인별로 따로 관리되어 합쳐서 보입니다. 랠리 지점은 모드가 하나만 표시하므로 마지막에 보낸 것이 남습니다.

## 아무것도 안 보인다면

- 플레이어가 PrayTeamView 모드와 Fabric API 를 설치했는지 확인해 주세요.
- `hasTeamView(player)` 가 `false` 라면 모드의 핸드셰이크가 아직 도착하지 않은 것입니다.
- 마커를 한 번만 보내고 있지 않은지 확인해 주세요. 3초 안에 다시 보내야 유지됩니다.
- 팀원이 뷰어와 같은 월드에 있어야 합니다.
- 서버의 `plugins` 폴더에 PrayTeamViewAPI 가 있고, 플러그인의 `plugin.yml` 에 `depend` 가 적혀 있어야 합니다.

## 프로토콜

채널은 모두 `prayteamview:` 네임스페이스이고, 정수는 빅엔디언, 문자열은 VarInt 바이트 길이 + UTF-8 입니다.

| 채널 | 방향 | 내용 |
|---|---|---|
| `hello` | 클라 → 서버 | `u16 version(1)` `i32 capabilities(예약)` |
| `snapshot` | 서버 → 클라 | `u16 version(1)` `i64 sequence` `i64 serverTick` `utf worldKey(≤128)` `varint count(≤30)` + 멤버 |
| `reset` | 서버 → 클라 | `u16 version(1)` `i64 sequence` |
| `rally_hello` | 클라 → 서버 | `u16 version(2)` `i64 epoch` |
| `rally_state` | 서버 → 클라 | `u16 version(2)` `i64 epoch` `i64 sequence` `bool present` [`f64 x,y,z` `i32 argb` `utf name(≤512)`] |

멤버: `u128 uuid` `i32 argb` `u8 flags` [flags&1: `f64 x,y,z`] [flags&2: `utf {"text":"이름"}(≤512)`]

- 모드는 sequence 가 이전보다 크지 않은 `snapshot` / `reset` 을 버립니다.
- 모드는 월드가 바뀔 때마다 epoch 를 올려 `rally_hello` 를 다시 보내고, epoch 가 다른 `rally_state` 를 버립니다.

## 직접 빌드하기

```bash
./gradlew build
```

결과물은 `build/libs/PrayTeamViewAPI-1.0.0.jar` 에 생성됩니다.

## 라이선스

[GPL v3](LICENSE.md)
