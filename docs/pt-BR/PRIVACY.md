# Política de privacidade

Se houver diferença entre esta tradução e o texto em inglês, vale o texto em inglês.

Hed Recorder, da Solvaris. Última alteração: 25 de dezembro de 2026.

[English](../../PRIVACY.md)

**Em resumo:** não recebemos nada de você. O Hed não tem conta, servidor nosso, anúncios, ferramentas de análise de uso nem relatórios automáticos de falhas. As gravações ficam no seu celular, a menos que você as envie para algum lugar.

## O que fica guardado no seu celular

- Gravações, transcrições, resumos, títulos, etiquetas e configurações, no armazenamento privado do app.
- Uma segunda cópia de cada gravação na pasta `Recordings/Hed`, para que ela continue existindo se o app for removido. Essa cópia também contém o título, as etiquetas, a pasta, os marcadores e as notas, a transcrição, o resumo e os textos criados a partir deles. O som nela é o original e o texto está inteiro, por isso os trechos que você cortou ou ocultou continuam podendo ser ouvidos e lidos nela. Ela não é criptografada, e outros apps com permissão para ler arquivos de áudio podem lê-la. Você pode mudar o local dela ou desativá-la em "Settings".
- As gravações que você bloqueia são criptografadas no celular e não têm essa cópia.
- As características da voz das pessoas, somente se você ativar o reconhecimento de quem está falando. São informações biométricas. Apagar uma gravação também apaga o que foi aprendido com ela, e desativar o recurso apaga todas essas informações do celular.

## O que pode sair do celular, e só quando você escolhe

| O quê | Para onde | Quando |
|---|---|---|
| Som e texto | O seu próprio computador em casa | Depois que você faz o pareamento escaneando um código. A conexão é criptografada |
| Um backup | O seu computador ou uma pasta que você escolher | Depois que você ativa o backup. Criptografado por padrão. As características da voz das pessoas só são incluídas se você pedir isso separadamente |
| Um backup criptografado | Um serviço que você escolher: Dropbox, Google Drive, Nextcloud ou outro servidor WebDAV, ou armazenamento S3 como Backblaze B2, Cloudflare R2, Wasabi, Amazon S3 ou o seu próprio servidor | Depois que você o adiciona em "Settings". Nada é enviado para lá sem criptografia. As características da voz das pessoas só são incluídas se você pedir isso separadamente |
| Tudo o que o Hed guarda | O seu celular novo | Quando você usa a função de transferência do próprio Android para mudar para um celular novo, se ela incluir o Hed. O Hed não criptografa essa transferência, mas as gravações bloqueadas continuam criptografadas |
| Som ou texto, sem criptografia | Uma pasta que você escolher para uma regra | Cada vez que essa regra é executada, sem que você toque em nada |
| Uma gravação ou um texto. Com tudo dentro, a gravação também leva o nome, a pasta, as etiquetas, os marcadores, o texto e o resumo, sem criptografia | Um app que você escolher | Quando você toca em "Share" ou "Export" |
| A lista das suas gravações e as que você baixar, com tudo dentro. Sem gravações bloqueadas nem trechos ocultos; os trechos que você cortou vão dentro | Um computador da sua rede, no navegador dele | Somente enquanto a tela de transferência está aberta, depois que você digita o código mostrado no celular. A conexão é criptografada |
| Texto sobre uma gravação, nunca som | Um endereço da web que você aprovou para uma regra | Quando uma regra que usa o endereço é executada. Você vê um exemplo do que será enviado antes de aprovar |
| Um pedido de arquivo | GitHub | Quando você toca para baixar um modelo |
| Um pedido da lista de versões | GitHub | Quando você toca para verificar se há atualização |

Nos dois últimos casos, nada sobre você ou suas gravações é enviado. Como qualquer site, o GitHub vê o seu endereço IP. Vale a política do próprio GitHub: https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

Uma gravação com tudo dentro, baixada no navegador ou enviada com "Share", é um único arquivo: o som com o nome, a pasta, as etiquetas, os marcadores e as notas, a transcrição, o resumo e os textos criados a partir deles. O arquivo não é criptografado. Ele também informa quando a gravação foi feita (data, hora e fuso horário) e quando ela foi pausada ou interrompida. Os trechos que você cortou também vão dentro, com som e palavras, e um player comum os reproduz. Os trechos ocultos nunca vão: no lugar deles soa um tom, as palavras deles são substituídas no texto e os marcadores deles são retirados, e uma gravação com trechos ocultos vai sem o resumo e sem os textos criados a partir dela. As características da voz das pessoas não vão no arquivo. Gravações bloqueadas não são enviadas desse jeito.

Um serviço que guarda o seu backup recebe os seus dados de acesso a ele e arquivos criptografados, que só a sua chave de recuperação abre. Ele não consegue ver o que há neles, mas vê quantos são, o tamanho deles, quando chegam e o endereço IP do seu celular. Quando você adiciona ou testa um lugar, o Hed também envia para lá um arquivo de teste minúsculo, sem nada sobre você, e o apaga. Vale a política do próprio serviço. O Dropbox e o Google Drive só existem nas versões do Hed compiladas com eles.

Em "Settings" há uma lista do que o Hed enviou pela rede: para o seu computador (inclusive cada gravação que um computador baixa no navegador), para os serviços que guardam o seu backup e para os endereços das regras. Compartilhamentos, exportações, arquivos de teste, arquivos que uma regra ou um backup grava em uma pasta e a lista de gravações que o navegador mostra não aparecem nela. O próprio Android pode mostrar ou guardar algumas coisas, como notificações, de acordo com as configurações dele.

## Permissões

- **Microfone:** para gravar, para um teste de três segundos antes de uma gravação, quando você pede, e para a gravação retroativa ("Look-back recording"), somente enquanto você a mantém ativada. Nesse modo, o microfone fica aberto e o Hed mantém no máximo os últimos cinco minutos, somente na memória RAM. Eles entram na próxima gravação, seja ela iniciada por você ou por uma das suas regras; caso contrário, são descartados. O Hed mostra uma notificação enquanto grava e enquanto a gravação retroativa está ativada, a menos que você tenha desativado as notificações dele.
- **Notificações:** para mostrar que a gravação está em andamento e para interrompê-la.
- **Impressão digital ou código de desbloqueio do celular:** para abrir o que você bloqueou. O Hed nunca os vê, só recebe um "sim" ou "não" do Android.
- **Internet e rede local:** somente para o que está na tabela acima e para receber os arquivos que você envia de um computador enquanto a tela de transferência está aberta.
- **Arquivos de áudio:** somente se você pedir para trazer de volta gravações de uma instalação anterior.
- **Calendário, Bluetooth, alarmes exatos:** somente se você criar uma regra que precise deles.
- **Estado da rede:** para saber se você está no Wi-Fi e se a conexão tem franquia. O backup para um serviço espera uma conexão sem franquia (normalmente Wi-Fi), a menos que você permita dados móveis; um modelo é baixado da página do projeto somente por uma conexão Wi-Fi ou por cabo sem franquia; e uma regra pode depender do Wi-Fi. Na transferência com um computador, ele serve também para encontrar o endereço do celular na sua rede e para parar quando essa rede cai ou muda.
- **Início após reiniciar ou atualizar:** para salvar uma gravação que foi interrompida e para reprogramar as tarefas agendadas e as suas regras.
- **Trabalho em segundo plano:** para continuar gravando, reproduzindo ou terminando um trabalho demorado com a tela apagada, com uma notificação.
- **Vibração:** para você sentir que uma gravação começou ou parou.

## Outras pessoas nas suas gravações

Você decide o que gravar e o que fazer com a gravação, e é responsável por cumprir a lei do lugar onde está. Não temos acesso às suas gravações, então não podemos abrir, alterar nem apagar gravações a pedido de ninguém.

## Como apagar

Quando você apaga uma gravação, ela vai para a lixeira por pelo menos 30 dias. Se preferir, você pode apagá-la definitivamente na hora. Quando ela é apagada definitivamente, a cópia dela em `Recordings/Hed` também é apagada. O próximo backup a apaga de todos os lugares em que o backup está ativado. Há duas exceções. Enquanto outro celular administra um backup (ou era este celular antes de o app ser instalado de novo), este celular não apaga nada lá até você escolher continuar esse backup a partir daqui. E o áudio que outro celular que usa o mesmo backup removeu dele mesmo só é apagado de lá quando você escolher. Um lugar que você desativou ou substituiu mantém o que já tem até que você apague lá. No seu próprio computador, um arquivo de backup apagado fica mais 30 dias em uma pasta chamada `removed`. Um serviço também pode manter por algum tempo os arquivos apagados, de acordo com as configurações dele. Os arquivos que você compartilhou ou exportou, ou que um computador baixou, continuam onde estão.

Você pode remover do celular o áudio de uma gravação para liberar espaço, depois que um backup fora do celular for lido de volta e estiver idêntico. A segunda cópia que o Hed acompanha no momento no armazenamento do próprio celular, como a de `Recordings/Hed`, é removida junto, e então o áudio está onde você escolheu fazer o backup. Uma cópia em um cartão de memória, em outro app, ou que o Hed não acompanha mais (por exemplo, de antes de o app ser instalado de novo) continua lá. Antes de o áudio ser removido, um pequeno arquivo é acrescentado a esse backup, para que outro celular que continue o mesmo backup não apague o áudio. Uma gravação assim fica na lixeira até você apagá-la.

Remover o app apaga tudo o que está nele. As cópias em `Recordings/Hed` e os seus backups continuam existindo até você apagá-los.

## Alterações e contato

As alterações nesta política aparecem no histórico deste arquivo. Dúvidas: https://github.com/solvaris-studio/hed-recorder/issues. As issues são públicas, então não inclua informações privadas.
