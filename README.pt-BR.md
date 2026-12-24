# Hed Recorder (הד)

Um gravador de voz para Android que nunca perde uma gravação, transforma fala em hebraico em texto no próprio celular e deixa tudo sob o seu controle.

[English](README.md)

**Esta é uma versão beta pública.** Guarde outra cópia das gravações que você não pode perder. O app pode fazer uma cópia sozinho.

## O que ele faz

- **Grava com segurança.** Cada segundo é salvo no armazenamento enquanto você fala. Se o celular desligar ou o app for encerrado, a gravação estará lá quando você abrir o app de novo.
- **Transcreve no celular.** Sem serviço de nuvem e sem conta. Toque em uma palavra para ouvi-la. A transcrição foi feita para o hebraico, incluindo termos em inglês no meio da fala.
- **Encontra o que você procura.** Pesquise por título, etiqueta, data ou qualquer coisa que tenha sido dita.
- **Edita sem estragar.** Corte, divida, junte e nivele o som. O original nunca muda.
- **Exporta** áudio em M4A, MP3, Opus, FLAC e WAV, e texto em TXT, Markdown, DOCX, PDF, SRT, VTT e JSON.
- **Faz backup** em um ou mais lugares: uma pasta, o seu próprio computador ou um serviço que você escolher (Nextcloud, outro servidor WebDAV ou armazenamento S3, e também Dropbox e Google Drive nas versões compiladas com eles). Por padrão, os dados são criptografados no celular: um serviço nunca recebe suas gravações nem textos sem criptografia, e para uma pasta ou o seu computador você pode desativar a criptografia.
- **Bloqueia gravações.** Uma gravação bloqueada é criptografada, e o app só a abre depois da sua impressão digital ou do código de desbloqueio do celular. Um código de recuperação abre a gravação em outro celular.
- **Funciona com regras.** Por exemplo: quando uma gravação terminar, transcrever e colocar em uma pasta.
- **Opcional: o seu próprio computador em casa** pode transcrever mais rápido, distinguir quem está falando, resumir e responder a perguntas. Esta parte é experimental. Veja [home/](home/README.md).

As telas do app estão em hebraico e inglês. Não há anúncios, rastreamento nem conta, e tudo é gratuito.

## Instalação

Você precisa do Android 12 ou mais recente e de um celular ARM de 64 bits, o que inclui quase todos os celulares dos últimos anos.

1. Baixe `hed-<version>.apk` em [Releases](https://github.com/solvaris-studio/hed-recorder/releases).
2. Abra o arquivo. O Android pede uma única vez a permissão para instalar pelo navegador.
3. Abra o Hed e leia a primeira tela.

Para receber atualizações automáticas, adicione `https://github.com/solvaris-studio/hed-recorder` ao [Obtainium](https://github.com/ImranR98/Obtainium) e ative "Include prereleases".

Para ter certeza de que o arquivo é nosso, compare o certificado de assinatura (SHA-256):

```
7447d24575c5955cdd2bcb05d237737683f58b637514dcb3513fa4844d29cd00
```

Essa é a impressão digital do certificado, não a do arquivo. Para vê-la: `apksigner verify --print-certs hed-<version>.apk`, com o programa que vem nas build-tools do SDK do Android.

## O modelo de fala

A transcrição precisa de um modelo de 874 MB, que não vem com o app. No Hed, abra "Settings", depois "Transcription and summary", e toque em "Download from the project page". O download é feito uma única vez e só por Wi-Fi. Há dois modelos menores opcionais: texto ao vivo durante a gravação (72 MB) e pesquisa por significado (123 MB).

## Privacidade

As gravações ficam no seu celular, a menos que você as envie para algum lugar. A lista completa do que pode sair do celular, e quando, está na [política de privacidade](PRIVACY.pt-BR.md).

## Gravação de conversas e a lei

As leis sobre gravar conversas variam de um país para outro, e algumas exigem o consentimento de todos os participantes. Verificar o que vale para você é sua responsabilidade. O Hed mostra uma notificação enquanto grava, a menos que você tenha desativado as notificações dele, e não tem modo oculto.

## Compile você mesmo

JDK 21, Android SDK 37.1, NDK 30.0.16248370 e SDK CMake 4.1.2. Defina `ANDROID_HOME` com a pasta do seu SDK ou escreva `sdk.dir=<folder>` em `local.properties`. A primeira compilação baixa o whisper.cpp do GitHub.

```
git clone https://github.com/solvaris-studio/hed-recorder
cd hed-recorder
./gradlew :app:assembleDebug
```

A compilação debug é só para testes: ela tem ações de teste que outros apps do celular podem usar, então não grave nada real com ela. Para o seu celular use `./gradlew :app:assemblePreview`. Uma compilação sua não pode ser instalada por cima do app oficial, e remover um app apaga as gravações guardadas dentro dele, então faça um backup antes.

Testes: `./gradlew testDebugUnitTest`. O gravador também é testado com encerramento forçado e com corte de energia de um emulador no meio de uma gravação: veja `scripts/`.

## Problemas e ideias

Abra uma [issue](https://github.com/solvaris-studio/hed-recorder/issues). As issues são públicas, então não anexe gravações nem transcrições. Para um problema de segurança, veja [SECURITY.md](SECURITY.md).

## Apoio

O Hed é gratuito. Se ele for útil para você, você pode apoiar o projeto no [Ko-fi](https://ko-fi.com/solvaris1), [Buy Me a Coffee](https://buymeacoffee.com/solvaris), [GitHub Sponsors](https://github.com/sponsors/DrummingBird1) ou [Patreon](https://patreon.com/Solvaris).

## Licença

Apache License 2.0, veja [LICENSE](LICENSE). Os trabalhos de terceiros que o Hed usa estão listados em [THIRD_PARTY.md](THIRD_PARTY.md).
