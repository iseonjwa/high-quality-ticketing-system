---
title: GitHub CLI와 Linear 커넥터는 어떻게 다른가
date: 2026-12-09
updated: 2026-12-09
asker: kye
level: 입문
tags: [github-cli, linear, mcp, tooling]
---

# GitHub CLI와 Linear 커넥터는 어떻게 다른가

## 질문
GitHub CLI는 우리가 아까 설치했던 Linear 플러그인이랑 어떻게 달라?

## 짧은 답
- 다루는 서비스가 다르다. GitHub CLI(`gh`)는 GitHub(저장소, PR, CI)를, Linear 커넥터는 Linear(이슈, 프로젝트, 마일스톤)를 다룬다.
- 연결 방식이 다르다. `gh`는 내 PC에 설치한 명령줄 프로그램이고 터미널에서 누구나 쓴다. Linear 커넥터는 Claude 앱에 붙인 MCP 서버(원격 서비스)라 Claude만 도구로 부른다.
- 로그인 위치도 다르다. `gh`는 `gh auth login`으로 PC에 토큰을 저장하고, Linear 커넥터는 Claude 앱에서 OAuth로 연결한다.

## 자세히
| | GitHub CLI (`gh`) | Linear 커넥터 |
|---|---|---|
| 정체 | PC에 설치한 실행 파일 | Claude 앱에 연결한 MCP 서버(`mcp.linear.app`) |
| 대상 | GitHub: PR 생성·수정, 이슈, CI 실행 결과, 릴리스 | Linear: 이슈 생성·수정, 라벨, 마일스톤, 댓글 |
| 쓰는 주체 | 사람(터미널)과 Claude(Bash 도구) 모두 | Claude만(도구 호출) |
| 인증 | `gh auth login`, 토큰은 PC에 저장 | Claude 앱의 연결 버튼(OAuth) |
| 설치 범위 | 이 PC | Claude 계정(커넥터 설정) |

둘은 서로 직접 대화하지 않는다. 이 프로젝트에서는 Linear의 GitHub 연동이 둘을 잇는다. 브랜치 이름이나 PR 제목에 `ISE-316`이 있으면 Linear 이슈에 PR이 자동으로 붙고, 머지되면 이슈가 Done이 된다(`docs/guides/git-workflow.md` 6절).

## 이 프로젝트에서는
- ISE-316: Linear 커넥터로 이슈를 만들고, `gh`로 PR을 만든다. 둘은 `ISE-316` 번호로 연결된다.

## 참고
- 2026-12-09 설치·연결하며 확인한 동작
