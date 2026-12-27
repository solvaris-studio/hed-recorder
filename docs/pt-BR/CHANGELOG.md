[English](../../CHANGELOG.md) · [עברית](../he/CHANGELOG.md) · [العربية](../ar/CHANGELOG.md) · [Deutsch](../de/CHANGELOG.md) · [Español](../es/CHANGELOG.md) · [Français](../fr/CHANGELOG.md) · **Português** · [Русский](../ru/CHANGELOG.md)

# Histórico de mudanças

## 0.21.0

A terceira versão beta pública.

**Guarde outra cópia das gravações que você não pode perder.** O Hed faz uma sozinho em `Recordings/Hed` e pode manter um backup criptografado.

Todas as mudanças desde a 0.20.0 estão abaixo.

### Novidades

- **Seus próprios tipos de gravação.** Crie-os em Configurações, em tipos de gravação, e defina a qualidade e o microfone de cada um. Regras e pastas inteligentes podem usá-los. Eles são guardados no arquivo de configurações e no backup.
- Um tipo que você criou pode mudar de nome. As regras e pastas inteligentes que o usam passam a usar o nome novo; as gravações feitas antes mantêm o antigo. Um tipo também pode ser excluído, e as gravações dele mantêm o nome dele.
- **Escolha quais tipos a tela de gravação mostra.** Cada tipo tem uma chave, e pelo menos um sempre fica.
- **Cancele uma gravação começada por engano:** um botão de lixeira na tela de gravação, que pergunta antes, e um botão "Cancelar" na notificação durante os primeiros 30 segundos (depois disso, o mesmo lugar é "Marcador"). O "Cancelar" da notificação não pergunta.
- Uma gravação cancelada vai para a lixeira por 30 dias. Nenhuma cópia dela é feita fora do app, e as regras não agem sobre ela.
- Quando você volta ao app depois de cancelar, uma barra avisa e oferece restaurar.

### Alterações

- **Transferir com um computador** saiu do menu da lista de gravações e foi para Configurações, em Backup e restauração. "Voltar" retorna para lá.
- Nomes mais curtos em Configurações, como "Transcrição" em vez de "Transcrição e resumo", e "Transferência para o PC" em vez de "Transferir com um computador".
- A maioria das linhas de explicação foi removida das linhas em Configurações e da linha de restauração da página de backup.
- O aviso sobre uma chave perdida de gravações bloqueadas agora é uma linha própria na página de privacidade.

### Correções

#### Gravação e salvamento

- Salvar uma gravação não espera mais a biblioteca inteira ser copiada.
- Apertar Gravar logo depois de Parar não é mais ignorado: a gravação começa quando a anterior é fechada.
- Uma codificação que falha não deixa mais meio arquivo para trás.

#### Regras, backup e transcrição

- Abrir o app não interrompe e reinicia mais uma regra ou um backup que está em execução.
- Uma regra que pediu para gravar enquanto outra coisa estava gravando é escrita no registro como ocupada.
- Uma regra que está sendo editada não se perde depois de um bloqueio ou de uma gravação.
- Uma mudança feita em uma gravação enquanto uma regra a lê não é deixada passar.
- A lista de textos aguardando transcrição não perde mais um deles quando duas ações a atualizam ao mesmo tempo.

#### Compartilhamento, restauração e transferência

- Um arquivo compartilhado com o app não é importado de novo quando o app é aberto pelos apps recentes.
- Uma restauração usa o arquivo de configurações mais novo.
- Um envio pelo navegador espera a sua vez e não falha.
- Um envio para o computador de casa que fica parado por 60 segundos é interrompido.
- O servidor do computador de casa diz o motivo quando recusa um arquivo.

#### Velocidade e relatórios

- Salvar a posição de reprodução não lê mais a gravação inteira de novo.
- Um relatório de falha agora diz o lugar exato no código.


Android 12 ou mais recente, ARM de 64 bits. Instala por cima da 0.20.0 e mantém suas gravações.

Problema conhecido, também na 0.20.0: se o celular desligar de repente, uma cópia extra pode ficar em `Recordings/Hed`, e excluir ou bloquear a gravação não a remove. Depois disso, olhe a pasta quando excluir ou bloquear algo particular.

Problema conhecido, também na 0.20.0: quando um lugar de backup está ativado e outro é desativado ou removido, a pergunta de exclusão ainda pode dizer que o backup será excluído, enquanto a cópia nesse outro lugar permanece.

Ainda não verificado: as mudanças desta versão foram testadas em um emulador, em hebraico e inglês. Em um celular real, só a atualização e a abertura do app foram verificadas. Não verificados: os outros idiomas na tela e a transferência para o PC a partir do novo lugar.

## 0.20.0

A segunda versão beta pública.

**Guarde outra cópia das gravações que você não pode perder.** O Hed faz uma sozinho em `Recordings/Hed` e pode manter um backup criptografado.

Todas as mudanças desde a 0.12.0 estão abaixo.

### Novidades

#### Transferir com um computador

- Uma tela nova, "Transferir com um computador", no menu da lista de gravações. Um navegador em um computador na mesma rede Wi‑Fi ou cabeada baixa gravações do celular e envia arquivos para ele. Nada é instalado no computador.
- A tela mostra o endereço inteiro para digitar no navegador.
- A conexão é criptografada (HTTPS) com um certificado que o celular criou, por isso o navegador diz que ela não é particular. A tela mostra a impressão digital do certificado, para comparar antes de continuar.
- O certificado é criado uma única vez, a chave dele fica no armazenamento seguro de chaves do celular, e a mesma porta é usada quando está livre, então o endereço continua o mesmo e o navegador consegue lembrar do celular.
- Um código de seis dígitos mostrado no celular deixa um navegador entrar, uma única vez. Depois disso o código fica oculto e aparece "Começar de novo". Outro navegador que abrir o endereço é avisado para começar de novo no celular. Cinco códigos errados interrompem a transferência.
- Funciona somente por Wi‑Fi ou rede cabeada, e somente para aparelhos nessa mesma rede. Nunca por dados móveis nem dentro de uma VPN.
- Funciona somente enquanto a tela dela está aberta. Sair da tela, trocar de app, bloquear, outra tela cobri-la, desligar o visor ou começar uma gravação interrompe a transferência. Enquanto isso, a tela do celular fica ligada.
- Ela também para depois de dez minutos sem uso, ou quando a rede é perdida ou muda. O celular diz por que parou (sem Wi‑Fi, dez minutos sem uso, códigos errados demais ou não foi possível iniciar) e oferece começar de novo.
- A tela mostra se está aguardando o computador, conectada, enviando ou recebendo, e quantas gravações foram enviadas.
- A tela diz que gravações bloqueadas não aparecem, que trechos ocultos são enviados como um tom, que trechos cortados também vão e que isso deve ser usado somente em uma rede de confiança.
- No Android 17, ela pede permissão para acessar aparelhos na rede local.
- A página no computador lista as gravações com nomes e detalhes, sem as bloqueadas. Ela marca as que têm os trechos cortados dentro do arquivo e as que têm os trechos ocultos como um tom. Está no idioma do app, da direita para a esquerda quando necessário.
- Você pode baixar uma gravação, ou as escolhidas (todas, quando nenhuma é escolhida), em um único arquivo ZIP, `Hed.zip`, no qual nomes iguais são numerados. Cada arquivo leva dentro o nome, os marcadores, o texto e o resumo.
- Os arquivos são enviados ao celular escolhendo-os ou arrastando-os para a página. Eles vão um depois do outro e esperam a vez enquanto outra transferência está em andamento, e o navegador avisa antes de você sair da página no meio.
- Arquivos vindos de um computador são apenas acrescentados. Nada no celular é renomeado ou removido.
- Para cada arquivo, a página diz o que aconteceu com ele: adicionado, já no celular ou na lixeira dele, sem som, não pôde ser lido, sem espaço, interrompido no celular, ou ainda não terminado (então olhe no celular).
- O celular recebe os arquivos como uma tarefa em segundo plano, então ela termina mesmo depois que você sai da tela. Um arquivo é recusado quando não há espaço suficiente, e sempre sobra espaço para uma gravação em andamento.

#### Compartilhar com tudo dentro

- Uma chave nova na janela de exportação, "Com tudo dentro": um único arquivo com o áudio, nome, pasta, etiquetas, marcadores, notas, transcrição, resumo e os textos feitos a partir deles.
- Ele é compartilhado pela folha de compartilhamento do celular, então também por Bluetooth. Não há formato a escolher nem salvamento em uma pasta.
- O arquivo não é criptografado. A janela avisa isso e diz o que acontece com os trechos cortados e ocultos.
- Os trechos que você cortou ficam dentro do arquivo, som e palavras, e um player comum os reproduz.
- Com trechos ocultos, o áudio é feito de novo com um tom no lugar deles, as palavras deles são substituídas, os marcadores deles ficam de fora, e o resumo e os textos escritos não são incluídos. Esse arquivo recebe uma identificação própria, para nunca ser confundido com o original, e receber o mesmo duas vezes é percebido.
- Gravações bloqueadas, na lixeira e não terminadas, e aquelas cujo áudio não está no celular, nunca saem dessa forma. Nada é entregue se uma gravação foi bloqueada, movida para a lixeira ou editada enquanto o arquivo dela estava sendo feito.
- Só vai o que é atual: não os títulos ou marcadores que você substituiu ou excluiu, nem as tarefas que você rejeitou.
- O progresso é mostrado enquanto os arquivos são feitos, e a prévia mostra também o texto cortado.
- O Hed recebe um arquivo assim com os detalhes, como uma gravação nova: desbloqueada, fora da lixeira e com tarefas apenas como sugestões. O que não pode ser lido nele fica de fora.
- Receber um arquivo do próprio Hed com exatamente o mesmo áudio devolve o som a uma gravação cujo áudio foi removido do celular, e tira essa gravação da lixeira se ela estiver lá. Uma pasta observada deixa a gravação que está na lixeira onde ela está, e não executa regras sobre o áudio que ela trouxe de volta.
- Se o áudio da gravação existente não está no celular e o arquivo traz outro áudio com a mesma identificação, o arquivo entra como uma gravação separada, a não ser que a existente esteja bloqueada. Enquanto o áudio ainda está no celular, um arquivo assim é informado como já existente.

#### Liberar espaço

- Uma página nova, aberta pela tela Armazenamento, remove do celular o áudio das gravações que você escolher. O nome, a transcrição, o resumo, as notas e os marcadores ficam.
- Ela oferece apenas gravações com backup fora do celular: em um computador de casa, um servidor ou um serviço na nuvem. Uma pasta não conta. As maiores vêm primeiro, cada uma com o lugar onde há backup dela, com "Selecionar tudo" e um botão que mostra quanto será liberado.
- Ela diz por que nada pode ser removido e quantas gravações mudaram desde o último backup, e oferece "Fazer backup agora".
- Antes de remover, ela diz que a única cópia ficará no backup, quanto será baixado para conferir, que é preciso guardar a chave de recuperação e quantas das gravações escolhidas não têm transcrição.
- Cada descrição e cada parte do áudio é lida de volta do backup e as impressões digitais são comparadas. O áudio só é removido se a gravação não mudou desde então, não está bloqueada e não está na lixeira.
- A segunda cópia no celular vai junto, inclusive uma mais antiga deixada em outra pasta e uma salva por meio de Downloads. A página avisa se ainda há cópias no celular fora do app, o Android pede que você remova as que só você pode remover, e uma cópia cujo endereço não pode ser lido é informada.
- Remover e trazer de volta são tarefas que podem ser canceladas. Cada uma termina com uma mensagem, como quantas gravações foram removidas e quanto espaço foi liberado.
- Uma gravação que não foi removida é listada com o motivo: mudou desde o backup, sem resposta, a cópia não confere, outro celular gerencia o backup, aguardando Wi‑Fi, arquivo danificado, não foi possível alterar os arquivos, ou bloqueada, na lixeira ou em transcrição.
- O áudio volta pela mesma página, pelo botão na lista ou pelo player, com uma mensagem clara quando ele não é encontrado, o backup não responde, é preciso Wi‑Fi ou falta espaço. Ele só é aceito se for o mesmo arquivo, byte por byte, e é gravado à parte antes de assumir o lugar.
- Na lista, uma gravação assim é marcada como "Áudio só no backup", e o botão de reproduzir dela vira "Trazer o áudio de volta". Ao abri-la, aparece um painel no lugar da onda, dos controles e da edição. A transcrição, as notas e os marcadores ficam.
- Exportar, compartilhar, dividir, salvar como nova, juntar, nivelar, citar e transcrever pedem para trazer o áudio de volta primeiro. Ela também não pode ser bloqueada antes disso.
- A transcrição automática, e a transcrição de uma seleção, pulam essas gravações (uma seleção diz quantas). Regras que precisam do áudio as pulam e escrevem o motivo no registro.
- Na lixeira, uma gravação assim nunca é apagada automaticamente depois de 30 dias, e os 30 dias recomeçam quando o áudio volta. Ao movê-la para a lixeira isso é explicado, a linha dela na lixeira diz que ela fica, e a pergunta antes de excluí-la definitivamente acrescenta que o áudio que só existe no backup também é excluído lá, e não vai sobrar nada dela. Esvaziar a lixeira pela tela Armazenamento pergunta o mesmo.
- Os detalhes da gravação dizem quando o áudio foi removido, onde havia backup dele e que ele não pode ser conferido enquanto não está no celular.
- Um backup nunca envia, substitui ou exclui o áudio guardado de uma gravação assim. Ele continua atualizando a descrição dela, e é marcado como o que tem a única cópia.
- Cada lugar de backup diz quando o áudio removido não é mais encontrado lá (e pede atenção), quantas gravações não foram enviadas para ele porque o áudio não está no celular e quantas que você excluiu aqui ainda são guardadas para outro celular, com "Excluir também deste backup". Esse sim vale apenas para as gravações sobre as quais você foi perguntado.
- Uma restauração coloca apenas o áudio de volta nas gravações que estão no celular sem ele, e não muda mais nada nelas.
- Antes de um lugar de backup ou o backup ser desativado, do computador ser desconectado ou outro ser pareado, ou de um backup novo ou criptografado ser começado, o app diz quantas gravações têm áudio que só existe lá.
- Um backup novo, a criptografia ou uma chave nova são adiados enquanto o áudio removido está somente no backup atual. "Começar mesmo assim" pergunta uma segunda vez. A chave do backup anterior é guardada, então o áudio ainda pode voltar dele, e ao excluir uma gravação assim o app avisa que ela não é excluída lá.
- Um celular que assume um backup não apaga o áudio que o outro celular removeu de si mesmo.
- Se dois celulares usam um backup, atualize os dois primeiro: a 0.12.0 não sabe que o outro celular removeu o áudio e ainda pode excluí-lo do backup.

#### Pastas inteligentes

- Uma pasta inteligente é uma pesquisa salva cujo conteúdo se atualiza sozinho. Pastas inteligentes são criadas, renomeadas, alteradas e excluídas na página de pastas e etiquetas. Excluir uma remove apenas a pesquisa.
- Condições: palavras (cada uma precisa estar no nome, no tipo de gravação, na pasta, nas etiquetas, na data, no resumo ou na transcrição), etiquetas que precisam estar todas lá, qualquer um de vários tipos de gravação (também importadas e editadas), uma pasta, somente favoritas, uma data (em qualquer período, os últimos 7, 30 ou 365 dias, ou entre duas datas) e a duração mínima e máxima em minutos.
- Ela não é salva sem um nome e pelo menos uma condição, com um nome já em uso, ou com um intervalo de duração ou de datas invertido.
- A página mostra quantas gravações cada uma encontra e a duração total delas. Cada uma também é um botão acima da lista de gravações que se combina com os outros filtros, e tocar nela na página abre a lista filtrada por ela. A pesquisa por significado fica dentro dela.
- "Os últimos tantos dias" avança com a data. Gravações bloqueadas e a lixeira nunca aparecem.
- Renomear uma pasta ou uma etiqueta atualiza as pastas inteligentes que procuram por ela (desfazer as devolve ao que eram), e remover uma avisa quais pastas inteligentes não vão encontrar nada.
- Elas fazem parte do backup e do arquivo de configurações, e voltam dos dois. Uma que não pode ser lida é pulada.

#### Idiomas

- As telas agora também estão em espanhol, árabe, russo, francês, alemão e português do Brasil, oito idiomas no total. A transcrição continua sendo feita para o hebraico.
- É possível escolher um idioma só para o Hed nas configurações de idioma por app do Android.
- As etiquetas em uma regra também podem ser separadas com uma vírgula árabe.

#### Outras novidades

- Cada um dos botões de marcador, nota, nome, texto ao vivo e microfone da tela de gravação pode ser ocultado em Configurações. Pausar e parar sempre ficam, e um botão de marcador oculto deixa o lugar vazio, para que eles não mudem de posição. A escolha faz parte do arquivo de configurações e do backup.
- Um alerta novo, "Sem gravar pelo Bluetooth", avisa quando o microfone Bluetooth escolhido não está em uso, enquanto o app continua tentando usá-lo.
- Transcrições, resumos e outros textos que você pediu agora são guardados em uma fila de espera. Eles não se perdem mais quando o app é fechado ou o celular reinicia: continuam quando o app é aberto, e também enquanto o celular está carregando com bateria suficiente.
- Um pedido que o computador de casa não pôde receber porque estava fora de alcance, ocupado, cheio ou com falha é guardado e feito de novo depois. Um que ele tentou e não conseguiu fazer é enviado três vezes e então marcado como falho. Um que foi começado três vezes sem nada ser feito espera por "tentar de novo".
- Quando o tempo diário do Android para tarefas longas acaba, o que foi terminado é mantido, o restante não é cancelado e continua quando o app é aberto, e uma mensagem avisa isso. "Tentar de novo" em uma notificação, quando o Android não deixa o trabalho começar, guarda o pedido até o app ser aberto.
- Uma mensagem de voz compartilhada e aberta em "Transcrever sem salvar" vai para o começo da fila.
- Com um leitor de tela, a barra de posição do player oferece pular o número escolhido de segundos e ir para o marcador ou parada anterior ou seguinte (dito com o horário), e nas ferramentas de edição também passos de um segundo e de um décimo de segundo.
- Um leitor de tela lê o código de transferência dígito por dígito.

### Alterações

- O aviso sobre uma gravação esperando para ser salva diz para liberar espaço se o armazenamento estiver cheio, e tem um botão que abre o armazenamento do celular.
- A explicação do botão de marcador dos fones de ouvido diz que, com um microfone Bluetooth, o fone pode tratá-lo como botão de chamada, e então nenhum marcador é adicionado.
- O app mantém 8 MB de reserva, para que mover para a lixeira, apagar e atualizar a lista ainda funcionem em um celular cheio.
- Depois de apagar, o app avisa quando uma cópia da gravação pode ter ficado fora dele.
- Esvaziar a lixeira pela tela Armazenamento faz a mesma pergunta que excluir pela lixeira, com o tamanho.
- Os textos para assumir um backup, começar um separado e criptografar dizem com mais precisão o que é enviado de novo e o que fica somente no backup antigo, e que um backup antigo que não era criptografado continua assim.
- A mensagem sobre uma chave de recuperação perdida diz para primeiro trazer de volta o áudio que está só no backup, com a chave que você anotou.
- A página de fala diz que a transcrição é feita para o hebraico.
- Na janela de falantes, mover um parágrafo para outro falante parece e é lido como uma ação, com uma seta, e não como algo para marcar.
- Excluir uma regra também esquece quais arquivos da pasta observada por ela já tinham sido vistos ou tentados.
- A parte da onda sonora que ainda não foi reproduzida está mais fácil de ver, também na barra de posição, e um trecho silencioso na onda de gravação tem uma linha embaixo, para não depender só da cor.

### Correções

#### Gravação e salvamento

- Terminar um salvamento, ativar ou desativar a escuta retroativa, ou um início que falhou não tiram mais a proteção (a notificação e o processador mantido acordado) de outro salvamento ainda em andamento.
- Um salvamento vai até o fim mesmo quando o Android fecha o serviço de gravação.
- Uma gravação começada pelo widget ou pelo bloco logo quando um salvamento terminava não é mais interrompida pela limpeza desse salvamento, e começar logo depois de parar não colide mais com a parada.
- Uma gravação que não pôde ser transformada em arquivo não some mais em silêncio. As abas de gravação e de lista mostram quantas estão esperando para ser salvas, com um toque para tentar de novo, e uma notificação avisa.
- Um salvamento que falhou por falta de espaço é tentado de novo depois que se libera espaço.
- O app não diz mais que tudo foi salvo enquanto um salvamento está esperando ou falhou. Ele só diz que uma gravação interrompida foi salva se ela realmente foi, e retira um aviso anterior de "salvo até aqui" quando o salvamento falha.
- Apertar gravar com o armazenamento completamente cheio diz que não há espaço em vez de derrubar o gravador, e uma gravação que não consegue começar não deixa uma pasta vazia.
- Um erro inesperado ao terminar uma gravação não derruba mais o gravador, o que podia levar junto uma gravação em andamento, e não faz mais isso de novo toda vez que o app é iniciado.
- Os pedaços brutos de áudio só são excluídos depois que os detalhes da gravação terminada foram lidos.
- A tarefa em segundo plano que resgata gravações não terminadas não espera mais para sempre quando uma delas não pode ser salva.
- A escrita de um arquivo pequeno que falha com o disco cheio não deixa mais o arquivo temporário para trás.
- Uma gravação ou uma escuta retroativa pedida antes de o microfone ser permitido ainda começa se a tela foi reconstruída nesse meio-tempo, por exemplo ao girar o celular.
- Com uma biblioteca grande, apertar gravar não espera mais a verificação de gravações não terminadas.
- O alerta de "nada foi ouvido" não dispara mais no momento em que uma ligação longa termina.
- Uma gravação em pausa deixa o celular dormir, a não ser que tenha um horário marcado para parar, em vez de gastar a bateria.
- Uma tela de gravação minimizada continua minimizada quando o celular é girado.

#### Microfone e Bluetooth

- Escolher um microfone Bluetooth agora abre a conexão de voz Bluetooth, então o som vem dele e não do microfone do próprio celular.
- Um microfone escolhido que se desconecta e volta, ou que é tomado por uma ligação, é pedido de novo.
- Regras que começam com um dispositivo Bluetooth não funcionavam em um celular real, porque o app não recebia os eventos de conexão e desconexão. Agora recebe, e um dispositivo com dois tipos de conexão conta uma vez só.

#### Celular cheio

- Mover para a lixeira, excluir definitivamente, renomear, marcar como favorita e editar marcadores em um celular cheio dizem que não há espaço em vez de travar.
- Abrir o app com o armazenamento cheio ou danificado não o trava mais enquanto ele limpa a lixeira antiga. Uma lista que não pôde ser lida mostra que o armazenamento está cheio em vez de parecer vazia, e a lista e outras telas atualizadas ao vivo tentam de novo.
- A reprodução não trava mais o app quando a posição de escuta não pode ser salva.
- Salvar uma regra, uma configuração, o padrão de nome de arquivo ou uma escolha de som, e adicionar ou remover uma palavra do dicionário, dizem que não há espaço e mantêm a página aberta em vez de travar. A página da regra só fecha depois que a regra foi gravada.
- A correção de uma palavra é mantida mesmo quando o dicionário não consegue aprendê-la.
- Quando várias gravações são movidas para a lixeira, bloqueadas ou apagadas juntas, uma que falha não interrompe mais as outras. Uma escrita que falha durante o bloqueio não deixa mais outras gravações desbloqueadas nem os nomes delas em notificações.
- Uma gravação pelo widget ou pelo bloco não é mais recusada por falta de espaço por causa do que uma importação, transcrição ou transferência de modelo interrompida deixou para trás: isso é limpo antes. Também é limpo quando um salvamento não encontra espaço.

#### Arquivos de trabalho e tarefas longas

- Os arquivos de trabalho de restauração, edição, junção, importação, transcrição rápida, transcrição no celular e envio de som ao computador de casa não ficam mais no cache que o Android esvazia quando o espaço está acabando. Assim, uma gravação não pode mais sair com parte do som faltando, e uma restauração não pode informar sucesso para uma que perdeu o som.
- Começar outra tarefa longa não exclui mais a pasta em que uma importação em andamento, ou uma importação feita por uma regra, ainda está escrevendo.
- A notificação "trabalhando" não fica mais presa depois que o trabalho terminou, com um botão Cancelar que não a remove.
- Uma segunda tarefa longa não pode mais rodar ao lado da primeira e compartilhar a barra de progresso e o botão Cancelar dela.
- Transcrições que o celular colocou na fila por conta própria para a hora do carregamento não continuam mais gastando bateria depois que ele é desconectado da tomada.
- Quando o tempo diário do Android para tarefas longas acaba, o serviço para sozinho, então o Android não encerra mais o app por deixá-lo rodando, e a notificação de progresso não volta.

#### Lixeira, exclusão e cópias

- Um relógio do celular que salta para a frente não esvazia mais a lixeira de uma vez. Uma gravação só é apagada depois de ser encontrada vencida duas vezes, com três dias de intervalo, então ela fica cerca de três dias a mais.
- Excluir definitivamente uma única gravação é perguntado com palavras no singular.
- As perguntas sobre lixeira e exclusão não prometem mais que um backup será excluído quando ele é mantido, porque outro celular o gerencia. Sem nenhum backup ativado, elas não dizem que um backup será excluído, e avisam que ativar o mesmo backup de novo pode excluir essas gravações dele.
- "Todas as gravações têm uma cópia" só é mostrado quando é verdade, contando as gravações bloqueadas que não têm nenhuma.

#### Edição e marcadores

- Adicionar, excluir ou editar marcadores rapidamente, ou antes de eles carregarem, não apaga mais outros marcadores e as notas deles.
- Vários cortes, ocultações ou desfazimentos em seguida são todos mantidos.
- Dividir, salvar como nova e juntar usam as edições como estão gravadas, e dizem que falharam se elas não puderem ser lidas, em vez de criar uma gravação sem os cortes ou os trechos ocultos.

#### Backup e restauração

- O backup automático, e a transcrição durante o carregamento, continuam funcionando depois de um reinício do celular ou de uma atualização do app, sem o app ser aberto.
- Uma gravação feita pelo widget ou pelo bloco sem abrir o app entra no backup pouco depois.
- Uma restauração que ativa a transcrição durante o carregamento já a agenda na hora.
- Ouvir uma gravação não a marca mais como alterada, então ela não entra de novo no backup nem é copiada de novo por isso.
- Restaurar um backup em um celular que já tem gravações próprias não muda mais o tipo de gravação escolhido.
- Uma restauração que fica sem espaço deixa o celular continuando com o mesmo backup, para que gravações novas não fiquem sem um, e avisa isso.
- A explicação sobre o computador de outra pessoa só aparece na janela de criptografia quando um lugar assim pediu criptografia.
- Um certificado alterado do computador de casa é mostrado no lugar de backup dele, com um botão para conectar de novo. A falta de permissão para a rede doméstica não é mais informada como se o computador estivesse fora de alcance.

#### Transcrição e modelos

- Cancelar uma transcrição não faz mais todas as outras na espera falharem.
- Uma transcrição cujo arquivo de som temporário desaparece não fica mais em círculos para sempre. Ela falha e pode ser tentada de novo.
- O cancelamento tem efeito também durante longos trechos em que ninguém fala.
- Um pedaço de som que não pode ser lido não é mais tratado como silêncio, com as palavras dele faltando na transcrição.
- Uma transcrição muito longa só desiste depois que o motor morre três vezes sem nenhum progresso entre elas, e não três vezes no total.
- Pedir um texto de novo enquanto ele ainda está parando depois de Cancelar não é mais ignorado, e cancelar bem na hora em que uma transcrição termina não deixa mais o resumo automático dela rodar.
- Gravações que esperam você escolher um modelo ainda são transcritas se a tela foi reconstruída nesse meio-tempo.
- Um arquivo de modelo baixado pela metade ou vazio não toma mais o lugar do modelo que funciona, e um arquivo bom não é recusado porque o primeiro pedaço dele chega muito pequeno.
- A janela e a notificação de download dizem qual modelo está sendo trazido (texto ao vivo, pesquisa por significado ou um arquivo), e não sempre o modelo de fala.
- A janela de uma mensagem de voz compartilhada diz que a transcrição foi interrompida (também depois de Cancelar na notificação) e oferece tentar de novo, em vez de uma barra de progresso sem fim. Quando o Android encerrou o app e a janela volta, ela lê a mensagem de novo.

#### O computador de casa

- Um computador que está ocupado, cheio, com falha ou mostrando um certificado alterado (com o conselho de conectar de novo e um aviso de que alguém pode estar se passando por ele) é informado como tal, e não como fora de alcance. Um arquivo de som que não pode ser lido no celular não é mais atribuído ao computador.
- Parear com um código vencido, ou sem a permissão para dispositivos próximos, diz qual dessas coisas está errada.
- Buscar o modelo de fala avisa quando o computador não reconhece mais o celular, o certificado dele mudou ou falta a permissão.
- No Android 17, as telas de transcrição, resumo, pergunta e fala, e uma mensagem de voz compartilhada, pedem a permissão para alcançar o computador, em vez de simplesmente falhar.
- Um falante sem nome é enviado ao computador e escrito nos resumos no idioma do pedido, hebraico ou inglês, e não no idioma da tela.

#### Regras e pastas observadas

- Uma gravação ou uma regra que não pode ser lida não interrompe mais todas as outras regras. Isso é anotado uma vez no registro das regras.
- Uma execução das regras que falha é tentada de novo mais tarde. Uma etapa que falha porque o celular está cheio é tentada de novo e escrita no registro, e uma regra cujo salvamento falhou pela metade com o disco cheio não pode rodar depois em todas as gravações antigas.
- Uma regra que transcreve ou resume espera até três dias por um computador de casa que não pode receber o trabalho, perguntando cada vez com menos frequência, em vez de falhar depois de algumas tentativas rápidas. Etapas que esperam também são verificadas depois que o celular reinicia.
- Etapas que precisam das palavras, como resumir, compartilhar, exportar o texto ou enviá-lo para um endereço, esperam até as palavras existirem.
- O registro das regras diz por que o computador de casa não fez uma etapa.
- Uma pasta observada que fica indisponível por pouco tempo, ou mostra só alguns dos arquivos, não faz mais todos eles contarem como novos, serem importados de novo e executarem a regra de novo. Um arquivo não é importado uma segunda vez quando a regra falha logo depois de importá-lo.
- Um arquivo observado que não pôde ser recebido é tentado de novo, com intervalos cada vez maiores, até oito vezes, em vez de ser marcado como visto. Um que não encontrou espaço é importado assim que houver espaço.
- Palavras em uma regra que representam a data ou a hora continuam sendo preenchidas depois que o idioma do app é mudado.

#### Widget

- Um widget adicionado ou redesenhado durante uma gravação mantém os botões de parar, pausar e marcador em vez de parecer ocioso, e o relógio dele continua do horário certo, também em pausa.
- Abrir o app redesenha o widget, então as palavras dele acompanham uma mudança de idioma.
- No widget de duas linhas, as palavras ficam embaixo dos ícones e diminuem para caber em vez de serem cortadas em um widget estreito: Gravar e os três tipos de gravação em repouso; Pausar, Retomar e Marcador durante a gravação.

#### Telas, giro do celular e idiomas

- Girar o celular, mudar o idioma ou o Android reconstruir a tela mantém a seleção (sem as gravações que sumiram nesse meio-tempo), o texto da pesquisa (sem o teclado aparecer), os filtros, a posição na lista, a oferta de dar um nome e guardar uma gravação recém-salva e um player aberto por uma notificação.
- Janelas abertas e o que foi digitado nelas também permanecem: uma pergunta, nomes, pastas, etiquetas e falantes, texto de marcador, ir para um horário, palavras escolhidas, a correção de uma palavra com as caixas dela, os menus de velocidade, pulo, resumo e escrita, as confirmações do armazenamento e as perguntas da página de pastas e etiquetas.
- Uma chave de recuperação ou um código de bloqueio novo na tela não é mais trocado por outro quando o celular é girado, e o seu progresso nessa janela permanece.
- Um nome que é em sua maior parte em hebraico, mas começa com uma palavra em inglês, corre da direita para a esquerda (e fica no mesmo lado da tela), um nome sem letras (uma data, um número de telefone) corre da esquerda para a direita, e os nomes da gravação em andamento, da que está tocando e da lista do que foi enviado correm na própria direção.
- Com texto grande, os nomes das abas e das gravações ocupam duas linhas, e a onda no player ocupa menos altura.
- O botão sob uma mensagem de problema fica abaixo das palavras em vez de apertá-las pelo lado.
- O link da política de privacidade em Configurações abre a política no idioma do app. Em hebraico, ele abria a em inglês.
- Dar nome a um falante também atualiza resumos e textos escritos feitos em um idioma diferente do da tela.

#### Compartilhamento e arquivos

- Compartilhar mais de 200 gravações de uma vez não fecha mais o app. Ele diz que até 200 podem ser compartilhadas e sugere salvá-las em uma pasta, e nas janelas de exportação de áudio e de transcrição o botão de compartilhar fica desativado, com o motivo acima dele. Salvar continua funcionando. Se o Android recusar um compartilhamento, uma mensagem é mostrada.
- Quando você compartilha a partir do Hed, a lista não oferece mais importar o arquivo de volta para o Hed nem transcrevê-lo com o Hed.
- Um arquivo do Hed que outro programa criou ou alterou não pode mais chegar bloqueado, fechado ou já na lixeira.
- Receber uma cópia M4A ou WAV do Hed que foi alterada fora do app não deixa mais a descrição antiga dentro, o que fazia toda segunda cópia da gravação nova falhar na conferência.
- Um MP3 que o Hed fez e outro programa etiquetou de novo, também no formato antigo ID3 2.3, é reconhecido e os detalhes dele são lidos corretamente.

#### Leitores de tela

- O relógio no player lê o horário, e não apenas que ele pode ser tocado para ir a um horário. O botão de velocidade diz a velocidade atual.
- Na tela inicial, o botão de voltar à gravação lê o tempo decorrido, a barra da gravação em andamento lê o que há nela, os botões redondos de gravar são anunciados como botões, e o widget diz quando a gravação está em pausa.
- Botões parecidos dizem sobre o que agem: desfazer uma edição, editar ou excluir um marcador (pelo texto e horário), desfazer no registro das regras (pela regra e horário), aceitar ou rejeitar uma tarefa, restaurar ou excluir na lixeira. Os botões de reproduzir de gravações sem nome dizem a data e a hora delas.
- Cada entrada do registro das regras é lida como um item, com o botão de desfazer à parte.
- Uma chave de recuperação ou um código de bloqueio novo é lido letra por letra, com uma pausa entre os grupos.
- Linhas que se abrem dizem se estão abertas, como licenças, mais opções de exportação e meses, e os títulos são marcados como títulos, entre eles o tipo de gravação na tela de gravação.
- Escolhas únicas são anunciadas como tais, com o estado: tipos de gravação, ordem de classificação, listas de pastas, formatos de exportação de áudio e transcrições, durações da escuta retroativa, os botões da página de tarefas e os botões, dispositivos e endereços do editor de regras. O menu de microfone diz qual está em uso, e os dias da semana são lidos com os nomes completos.
- Linhas que podem ser pressionadas são anunciadas como botões: marcadores, gravações e a janela de ordenação delas, pastas e etiquetas, nomes de falantes, cartões de regras, linhas do armazenamento, textos escritos e linhas de resumo, trechos citados em respostas e a linha que diz que uma gravação foi salva, que também está mais alta.
- Itens da verificação de preparação que precisam de atenção têm um sinal de alerta, e não só outra cor, e são lidos como precisando de atenção.
- Um parágrafo da transcrição diz quando palavras nele foram cortadas, ficam ocultas ao compartilhar ou podem estar erradas. A barra de ações das palavras escolhidas é uma parte própria da tela.
- É avisado quando algo aparece sozinho: o backup sendo examinado antes de uma restauração, uma chave ou um código errado, uma falha do texto ao vivo, o texto de uma mensagem de voz compartilhada ficando pronto, ou que nenhuma fala foi encontrada.

### Privacidade e segurança

- A biblioteca de IA no aparelho voltou do ONNX Runtime 1.32.0 para o 1.28.0, então o app não contém mais o código de telemetria da Microsoft. Na 0.12.0, a parte que o inicia foi removida, e nenhuma conexão vinda dele foi vista.
- O app não declara nenhuma permissão nova. As permissões de rede agora também são usadas para a transferência, e o app aceita conexões somente enquanto a tela de transferência está aberta.
- Marcadores dentro de trechos ocultos não são mais levados para uma gravação criada dividindo, juntando ou salvando como nova.
- Uma gravação nova criada a partir de uma com um trecho oculto não recebe mais como nome o título que o resumo deu a ela.
- Um trecho oculto que chega ao fim de uma gravação cobre também o último pedaço de som e palavras.
- A lista do que foi enviado registra um envio somente depois que o computador respondeu como o computador pareado, e nada quando falta a permissão e nada saiu do celular. Toda gravação que um computador baixa é listada antes que o primeiro byte dela saia.
- A fila de espera dos textos guarda apenas identificações de gravações e nenhuma palavra, mensagens de "Transcrever sem salvar" nunca são escritas nela, e um pedido é descartado se a gravação dele foi movida para a lixeira ou bloqueada nesse meio-tempo.
- A política de privacidade, em todos os idiomas dela, agora diz que a segunda cópia em `Recordings/Hed` guarda o som original e o texto inteiro, então trechos que você cortou ou ocultou ainda podem ser ouvidos e lidos ali.
- Ela descreve a transferência com um computador e o arquivo com tudo dentro: sem criptografia, com os trechos cortados e com data, hora, fuso horário e pausas, nunca com os trechos ocultos nem dados de voz, e permanecendo onde quer que tenha sido salvo mesmo depois que você exclui a gravação.
- Ela descreve a remoção do áudio depois de um backup conferido: a segunda cópia vai junto, a gravação fica na lixeira até você excluí-la, um arquivo pequeno é acrescentado ao backup, e cópias que o Hed não acompanha mais permanecem.
- Ela aponta os dois casos em que excluir no celular não exclui de um backup: outro celular o gerencia (até você escolher continuar esse backup a partir deste celular), ou outro celular removeu esse áudio de si mesmo. E que a lixeira guarda uma gravação por pelo menos 30 dias.
- Ela agora explica permissões que o app já tinha: o estado da rede, iniciar depois de um reinício ou de uma atualização, trabalhar em segundo plano e vibração.

### Por dentro

- A transferência é um pequeno servidor HTTPS dentro do app, no único lugar que abre conexões de rede e agora também o único que escuta. Ele escuta na porta 8765 ou em uma aleatória, limita quantas conexões ficam abertas, quão grande e lenta uma requisição pode ser e por quanto tempo nada pode se mover, e envia cabeçalhos estritos de segurança para o navegador e uma política de segurança de conteúdo. Os downloads são links comuns que abrem em uma aba nova.
- Os nomes dos arquivos recebidos são limpos, e uma transferência de dados roda por vez.
- Uma descrição em um arquivo recebido que seja maior que 32 MiB ou que o próprio arquivo é recusada, os títulos são cortados em 200 caracteres e limpos de caracteres de controle, uma descrição ilegível de outro programa é retirada, e arquivos recebidos pela metade são limpos.
- O gravador muda de estado em uma única thread, o que fecha condições de corrida entre salvar, começar e parar. Um salvamento que sobrevive ao serviço é mostrado como em salvamento e não é pego uma segunda vez.
- Os eventos de Bluetooth têm um receptor próprio, os textos em espera têm uma tarefa própria para a hora do carregamento, e as sobras são limpas quando o app inicia.
- O banco de dados da biblioteca passou da versão 6 para a 7. Uma gravação sem o áudio é marcada em `away.json`, com a impressão digital, o tamanho e os lugares de backup do áudio, e nenhuma segunda cópia é feita para ela de novo. As pastas inteligentes são guardadas em `smart.json`, onde um arquivo danificado é posto de lado e não sobrescrito, e campos desconhecidos são mantidos.
- Os avisos de terceiros correspondem ao que o ONNX Runtime 1.28.0 contém.
- As compilações de lançamento saem iguais de uma compilação para outra, como preparação para o F-Droid. A compilação de lançamento é reduzida, mas não é mais otimizada, e o pacote do app não é dividido por idioma.
- Os módulos de código estão agrupados nas pastas `core/` e `features/`, com os mesmos nomes.

### O servidor do computador de casa

- Depois de responder que está ocupado ou sem espaço, o servidor recebe o restante do envio, para que o celular receba a resposta em vez de uma conexão quebrada.


Android 12 ou mais recente, ARM de 64 bits. Instala por cima da 0.12.0 e mantém suas gravações.

Problema conhecido, também na 0.12.0: se o celular desligar de repente, uma cópia extra pode ficar em `Recordings/Hed`, e excluir ou bloquear a gravação não a remove. Depois disso, olhe a pasta quando excluir ou bloquear algo particular.

Problema conhecido: quando um lugar de backup está ativado e outro é desativado ou removido, a pergunta de exclusão ainda pode dizer que o backup será excluído, enquanto a cópia nesse outro lugar permanece.

Ainda não verificado: a maior parte das novidades foi testada somente em um emulador (em um celular real: a atualização sobre a 0.12.0, a transferência com um computador e o widget). Também não verificados: celulares dobráveis, microfones Bluetooth e USB, regras de Bluetooth, envio por Bluetooth, TalkBack, restauração de um backup em um celular real, serviços reais Nextcloud e S3, e os novos idiomas por pessoas que os falam. Estas correções não foram testadas nem em um emulador: o Android limpando o cache durante uma tarefa longa, marcadores tocados em rápida sucessão e a lixeira depois que o relógio salta. Se algo der errado, abra uma [issue](https://github.com/solvaris-studio/hed-recorder/issues), sem gravações nem transcrições nela.

## 0.12.0

A primeira versão beta pública.

**Guarde outra cópia das gravações que você não pode perder.** O Hed faz uma sozinho em `Recordings/Hed` e pode manter um backup criptografado.

- Android 12 ou mais recente, ARM de 64 bits.
- Backup criptografado em uma pasta, no seu próprio computador, ou em armazenamento Nextcloud, WebDAV ou S3 que você escolher. Desativado até você ativar.
- A transcrição precisa de um modelo de 874 MB. O Hed o baixa quando você toca, somente por Wi‑Fi.
- A parte que roda em um computador de casa é experimental.

Ainda não verificado: celulares dobráveis, microfones Bluetooth e USB e uma passagem completa de escuta com o TalkBack. Se algo der errado, abra uma [issue](https://github.com/solvaris-studio/hed-recorder/issues), sem gravações nem transcrições nela.
