# ViceWave com sing-box MT

O teste usa o Wi-Fi do CarPlay para chegar ao iPhone e solicita saída pela rede celular. O perfil é local e dispensa servidor pago. O tráfego usa a franquia de dados do iPhone. A rede do ZLink precisa permitir conexões da central ao telefone.

## Preparação com o carro parado

1. Instale o APK na central. Com o proxy desligado e a central na internet, entre no Spotify. Se a conta já estiver conectada, mantenha a sessão. O navegador de autorização fica fora do proxy.
2. No iPhone, instale o [sing-box MT](https://apps.apple.com/br/app/sing-box-mt/id6785326793) e salve o arquivo ViceWave-sing-box.json em Arquivos.
3. Conecte o CarPlay sem fio com o Acesso Pessoal desligado. Nos ajustes de Wi-Fi, abra os detalhes da rede do carro e anote o endereço IPv4 do iPhone. O endereço do roteador é outro.
4. No sing-box MT, importe o arquivo como perfil local, selecione o perfil e inicie. Autorize a configuração de VPN e o acesso à rede local se o iOS pedir. Não é necessário instalar certificado. Não habilite o encaminhamento de todas as redes.
5. Na tela Proxy do ViceWave, informe apenas o IPv4. Toque em Testar. O teste usa o endereço digitado mesmo antes de ativar o interruptor. Ele verifica HTTPS sem enviar a sessão nem tocar música.
6. Bloqueie o iPhone, aguarde dois minutos e teste de novo. Se funcionar, ative o interruptor, salve e toque em Atualizar Spotify. Repita o teste depois de alguns minutos e ao reconectar o carro.

## Limites e diagnóstico

- Sem resposta desde o primeiro teste, confira se o endereço mudou, a permissão Rede Local e os registros do sing-box. Sem conexões recebidas, o ZLink pode isolar a rede do Android. Se elas chegam, confira a saída celular, o DNS e as mensagens do perfil.
- Se funcionar apenas com a tela ligada, o teste de funcionamento em segundo plano falhou. Anote os horários e compare os registros dos dois aplicativos.
- Para voltar à conexão normal, desligue o interruptor e salve. Não se altera o proxy do Android. Com o proxy ativado, falhas não fazem o ViceWave tentar a internet direta.
- A porta HTTP 17890 aceita clientes de redes IPv4 privadas e link-local sem senha. O perfil restringe os destinos a api.spotify.com e accounts.spotify.com em TCP 443. O DNS do perfil usa Cloudflare por HTTPS. Ative apenas na rede confiável do carro e pare o perfil ao sair. Não compartilhe tokens ou credenciais nos logs.

O teste do emulador usa uma instância de sing-box no computador com entrada limitada ao loopback e saída normal, sem simular o rádio celular do iPhone. Não comprova a conectividade do ZLink.

## Central do carro e testes de campo

- Modelo exibido em “About car device” — K2401P, Android 13 informado pela central, 4 GB de RAM e 64 GB de armazenamento. CarPlay sem fio pelo ZLink.
- A tela de informações mostrou 172.20.10.12 na central. A foto não confirma qual rede estava ativa.
- Com CarPlay, o ViceWave registrou a central em wlan0 com 192.168.43.166/24 e, em outra conexão, 192.168.43.203/24. Os endereços podem mudar.
- O Safari alcançou o teste inverso na central 192.168.43.203. A central identificou o iPhone em 192.168.43.153. A conexão TCP da central para 192.168.43.153 na porta 17890 expirou após cerca de 5 segundos, inclusive após reiniciar o sing-box.
- Pendente — testar com CarPlay ativo e sing-box desligado se o Chrome da central abre o endereço de compartilhamento Wi-Fi exibido pelo VLC no iPhone.
