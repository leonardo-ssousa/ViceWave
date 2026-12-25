# ViceWave

Protótipo de uso pessoal para Android 8 ou superior. As 25 capas usam arquivos WebP da pasta Assets. Consulte Assets/nomes.txt para substituí-los. A reprodução local usa a saída de áudio do Android. A consulta ao Spotify é somente leitura.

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

Toque na capa central ou mude de estação para iniciar a fila local aleatória. As setas de faixa consultam o catálogo. Desligar encerra a reprodução local. A disponibilidade de áudio em segundo plano junto com o ZLink depende do gerenciamento de áudio da central. O app não envia arquivos para o Spotify e não modifica sua biblioteca.
