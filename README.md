# Tom Certo

App Android que muda o tom de vídeos do YouTube, com reprodução em tempo real e download em MP4.

- Busca no YouTube (ou cole/compartilhe um link).
- Tom de -12 a +12 semitons em tempo real.
- **Salvar no app:** guarda o vídeo original; o tom usado em cada um fica memorizado.
- **Baixar para a galeria:** grava um MP4 já no tom escolhido em `Movies/TomCerto`.
- Playlists com avanço automático e reprodução em segundo plano.
- Tela cheia, busca que carrega mais resultados ao rolar e recomendações na tela do player.
- Gestos no player: arraste o vídeo para baixo para minimizar, para cima para tela cheia.
- Modos de reprodução (sequência, aleatório, repetir), salvar ou baixar só a música e tocar arquivos de uma pasta do celular.
- Sugestões na tela inicial a partir do histórico local, fila de downloads em segundo plano e letras/descrições escritas por você.

Requer Android 10 ou superior.

**Atenção:** os vídeos salvos no app são apagados se ele for desinstalado. Configure a assinatura
(abaixo) antes de salvar muitos vídeos, para poder atualizar sem desinstalar.

## Compilar no GitHub Actions

1. Crie um repositório no GitHub e envie estes arquivos para a branch `main`.
2. Abra a aba **Actions** e aguarde o workflow **APK**.
3. Baixe o artefato `tom-certo-apk` (um .zip com o APK).

Para publicar uma versão com link direto: `git tag v0.1.0 && git push origin v0.1.0`.

## Instalar

- Pelo cabo: `adb install -r app-debug.apk` (só precisa do Android Platform Tools).
- Ou abra o APK no celular. No Brasil, apps de desenvolvedores não verificados podem exigir o
  fluxo avançado de instalação do Android.

## Assinatura (recomendado)

Se você já recebeu o arquivo com os três valores prontos, basta criar os secrets descritos abaixo.

Sem uma chave fixa, cada build é assinado com uma chave diferente e o Android recusa atualizar
o app instalado (seria preciso desinstalar antes). Para evitar:

```bash
keytool -genkeypair -keystore app.keystore -alias tomcerto -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 app.keystore
```

Em **Settings > Secrets and variables > Actions**, crie `KEYSTORE_BASE64` (saída do segundo comando),
`KEYSTORE_PASSWORD` e `KEY_ALIAS` (`tomcerto`). Nunca envie o arquivo `.keystore` ao repositório.

## Limitações

- Vídeos em até 1080p, apenas nos formatos H.264/AAC (MP4).
- Lives e vídeos com restrição de idade, privados ou exclusivos para membros podem não abrir.
- Quando o YouTube muda, a extração quebra. Atualize a versão do NewPipeExtractor em `app/build.gradle.kts`.

## Licença e avisos

GPL-3.0 (ver `LICENSE`). Usa [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0),
[Signalsmith Stretch e Linear](https://github.com/Signalsmith-Audio/signalsmith-stretch) (MIT, em
`app/src/main/cpp/vendor`) e AndroidX Media3 (Apache 2.0). Inspirado em
[joh9911/Transpose](https://github.com/joh9911/Transpose).

Projeto sem vínculo com o YouTube ou o Google. Baixar conteúdo pode violar os termos do YouTube e
direitos autorais; use apenas com conteúdo que você tem permissão para baixar.
