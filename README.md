# ViceWave

Protótipo de uso pessoal para Android 8 ou superior. As 25 capas usam arquivos WebP da pasta Assets. Consulte Assets/nomes.txt para substituí-los. A reprodução local usa a saída de áudio do Android. Sem pasta vinculada, o seletor pode controlar a reprodução pelo Spotify Connect.

## Continuar em outro computador

Clone o repositório e abra a raiz no Android Studio. Configure o JDK 17, o SDK Android 35, Build Tools 34.0.0 e Platform Tools. Para usar o terminal do Windows, defina `JAVA_HOME` e `ANDROID_HOME` ou indique o SDK em `local.properties`. O Gradle Wrapper está no repositório. A primeira compilação precisa de internet.

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest signingReport
```

Use o APK novo em `app/build/outputs/apk/debug/app-debug.apk`. O APK na raiz é antigo. A pasta `.tools`, as chaves de assinatura, os emuladores, as sessões de login e a biblioteca pessoal não acompanham o clone. Os catálogos JSON e as capas estão no projeto.

**Ponto de retomada** — A reprodução da pasta offline foi testada com troca de estação e avanço da programação. Os quatro testes simulados do App Remote passaram. A validação com downloads do Spotify ainda está pendente. No último teste, o login funcionou no Chrome do emulador, mas o aplicativo nativo recusou a senha. Para retomar, use um Android físico ou crie no Device Manager um Android 13 com Google Play, entre no app Spotify Premium e siga a seção de App Remote abaixo. Cadastre o novo SHA-1 no painel do Spotify sem remover os anteriores.

Os scripts de emulação esperam AVDs chamados `VicePlay33` (Google Play) e `ViceWave33` (teste local). Para o teste do Spotify basta o primeiro. Em outro PC, também é possível iniciar o dispositivo diretamente pelo Android Studio.

## Windows nesta máquina

Na raiz do projeto, use o PowerShell. O script configura as ferramentas locais em `.tools` só para o comando executado. Essa pasta e o dispositivo virtual não são versionados.

```powershell
.\android-env.cmd gradlew.bat assembleDebug
.\emuladores-leves.cmd wave
```

Com o emulador aberto, execute em outro terminal na raiz do projeto. Se houver mais de um dispositivo, indique o serial desejado com `adb -s SERIAL`.

```powershell
.\android-env.cmd adb devices
.\android-env.cmd adb install -r app/build/outputs/apk/debug/app-debug.apk
.\android-env.cmd adb shell am start -n br.radio.central/br.radio.MainActivity
```

## Teste offline

O catálogo embarcado é `app/src/main/assets/stations.spotify.json`. A reprodução local compara título e artista mesmo quando a faixa não tem ID do Spotify. Em modo avião, abra **Pasta offline**, escolha uma pasta com arquivos de áudio e confira o total reconhecido. Abra o seletor e toque na capa de uma rádio com arquivos correspondentes. A pasta vinculada tem prioridade até você tocar em **Desvincular**. Essa ação mantém os arquivos no armazenamento.

## Desenvolvimento no Linux

Neste computador, abra um terminal na raiz do projeto e execute

```bash
source android-env.sh
gradle assembleDebug
```

O ambiente em `.tools` inclui Corretto 17, Gradle 8.9, Android SDK 35, Build Tools 34 e ADB. O script só altera a sessão do terminal. Em outra máquina com JDK 17 e Android SDK configurados, use `./gradlew assembleDebug`.

O APK fica em `app/build/outputs/apk/debug/app-debug.apk`. Com um dispositivo autorizado via USB, use `adb install -r app/build/outputs/apk/debug/app-debug.apk`. Também é possível copiar o APK por pendrive e abrir no gerenciador de arquivos da central.

## Teste com o veículo estacionado

1. Abra ViceWave e toque em Abrir seletor. Arraste as capas, selecione uma e reabra para conferir a última escolha.
2. Toque em Ativar botão flutuante, autorize a exibição sobre outros apps apenas para ViceWave e toque novamente em Ativar.
3. Abra o ZLink. Arraste o botão para longe dos controles do mapa e do SYNC.
4. Toque no botão, selecione uma estação e confira se o ZLink reaparece conectado e com o áudio inalterado. O logo no botão indica a estação. Voltar ou tocar na metade inferior fecha o seletor e mantém a estação escolhida. Desligar restaura o símbolo do ViceWave sem interromper o Spotify.
5. Para encerrar o serviço, abra ViceWave e toque em Remover botão.

O botão não inicia automaticamente após reiniciar a central. Se o fabricante bloquear a sobreposição, registre a versão do Android e em qual passo o teste parou.

## Catálogo 0.3

[GTABase](https://www.gtabase.com/gta-6/radio-stations/) forneceu títulos, artistas e seis logos. [Wikily](https://wikily.gg/gta-6/radio-stations) complementou a lista de estações. A contagem de 806 entradas inclui repetições e exclui as seções de álbum, trilha instrumental e músicas avulsas. A inclusão manual de “Cintura Ignorante” de 2ZDinizz na The Wipe elevou o total para 807. Apenas WKTT está sem faixas. Use as setas abaixo do nome para consultar as faixas. Quando o carrossel para, a estação central fica selecionada automaticamente. Tocar na capa central também fecha o seletor. Para testar o APK compilado neste Linux, execute `./emular.sh`.

## Áudio local sem playlists (0.14)

Com o carro estacionado, toque em Escolher pasta de músicas e autorize uma pasta do Android ou do pendrive. O app lê as subpastas e compara nomes como Artista - Título.mp3 ou Título - Artista.flac, além de tags de artista e título. As comparações ignoram acentos, caixa e pontuação. Só uma pasta fica vinculada. Para atualizar o índice, selecione a pasta novamente. Desvincular libera o acesso sem apagar os arquivos.

Toque na capa central ou mude de estação para sintonizar a programação local. Cada rádio usa o relógio do Android e as durações dos arquivos disponíveis na pasta. Voltar à rádio ou reiniciar o app leva ao ponto atual da programação. A primeira abertura do seletor após a atualização mede as durações da biblioteca existente. Se uma duração não puder ser lida, vale a do catálogo ou uma estimativa. As setas consultam as faixas locais da estação. Desligar encerra a reprodução local. A disponibilidade de áudio em segundo plano junto com o ZLink depende do gerenciamento de áudio da central. O app não envia arquivos para o Spotify e não modifica sua biblioteca.

## Spotify no Android da central (App Remote)

O modo **Spotify neste Android** usa o [SDK oficial 0.8.0](https://github.com/spotify/android-sdk/releases/tag/v0.8.0-appremote_v2.1.0-auth) incluído em `app/libs`. O SDK controla o app Spotify. A seleção de músicas segue os IDs e as durações de `stations.spotify.json`. O ViceWave não consulta a lista de downloads do Spotify e uma rádio pode pedir uma faixa indisponível. Enquanto o App Remote estiver ativado, a pasta de MP3 e a Web API ficam fora da seleção. Desativar o App Remote restaura as opções anteriores.

1. No Dashboard do Spotify, confira o pacote `br.radio.central`, o SHA-1 do certificado do APK instalado e a URI fixa `http://127.0.0.1/callback`. Obtenha o SHA-1 com `.\android-env.cmd gradlew.bat signingReport`. A chave debug muda entre máquinas.
2. Com a central online, faça login no Spotify Premium e autorize o ViceWave em **Conectar App Remote**. Use uma playlist já baixada no Spotify desse Android. Para o teste de uma faixa, a The Wipe usa o ID `5gkGWyvNHFpXYCWDz7I1Xp`.
3. Desative o App Remote, desligue Wi-Fi e dados móveis e reconecte. A [autorização offline](https://developer.spotify.com/documentation/android/tutorials/getting-started) exige uma conexão bem-sucedida nas últimas 24 horas com os mesmos parâmetros.
4. Toque em **Testar The Wipe**. Em **Logs**, confira o desvio entre a posição do Spotify e a programação. O teste exige que o URI corresponda e a posição avance em duas leituras. O limite adotado é 1500 ms. Repita depois de sair e voltar à rádio. Ouvir o áudio e confirmar a saída da central requer um teste separado.
5. Rode `.\android-env.cmd gradlew.bat testDebugUnitTest` para os testes simulados. Eles não usam conta Spotify.

O Android com Play Store desta máquina usa o AVD `VicePlay33`. Para abri-lo após fechar a janela, execute `.\emuladores-leves.cmd play`. O Android mantém as preferências de tela e os dados entre reinicializações. Com ambos os emuladores abertos, use `.\android-env.cmd adb -s emulator-5582` seguido do comando desejado.
Para abrir ambos, use `.\emuladores-leves.cmd` sem argumentos. Os dois AVDs locais usam 896 × 504, 160 dpi, 30 Hz configurados, dois núcleos virtuais e 2 GB de RAM cada. O script usa a GPU do computador.
