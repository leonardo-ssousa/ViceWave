# ViceWave no emulador Android

Abra o terminal do VS Code na pasta do projeto. Se estiver em outra pasta, execute:

```bash
cd ~/Projetos/gta-vi-radio
```

## Abrir o Android 15

O Android 15 é o padrão. O script instala o último APK compilado e abre o ViceWave.

```bash
./emular.sh
```

## Compilar alterações e abrir o Android 15

Salve os arquivos no editor antes de executar os comandos.

```bash
source android-env.sh
gradle assembleDebug && ./emular.sh
```

## Abrir o Android 11

Use esta versão para testar o degradê quando o desfoque não estiver disponível.

```bash
./emular.sh 11
```

## Acompanhar as trocas de estação no Logcat

Com o emulador aberto, use um segundo terminal na pasta do projeto.

### Android 15

```bash
source android-env.sh
adb -s emulator-5562 logcat -s ViceWaveSelector:D
```

### Android 11

```bash
source android-env.sh
adb -s emulator-5560 logcat -s ViceWaveSelector:D
```

No ViceWave, toque em **Atualizar Spotify** e confirme que há um dispositivo ativo. Troque de estação e espere o carrossel parar. O evento aparece no terminal se a estação tiver faixas e o aplicativo tiver identificado o dispositivo ativo.

Pressione **Ctrl + C** para parar de acompanhar os logs sem fechar o emulador.
