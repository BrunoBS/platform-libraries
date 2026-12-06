# platform-messaging

Módulo de integração de mensagens da Platform Libraries. Os contratos compartilhados de erros, mensagens e validação ficam em `platform-messaging-core`; este módulo fornece resolução de mensagens, integração web e leitura de mensagens publicadas no cache Redis via `platform-redis`.

O consumidor normalmente declara `platform-messaging` e configura o cache Redis quando necessário. O Messaging não configura nem consulta um datasource JDBC. Não precisa declarar `platform-messaging-core` nem o starter Spring Redis separadamente para usar o cache Redis fornecido pela plataforma.

O Dynamic Bundle pode usar `ApiMessageCachePublisher` para publicar mensagens no mesmo cache. O contrato aceita reconciliação por identificador da mensagem e substituição completa do catálogo. A substituição completa deve ocorrer somente depois que o Workspace terminar de ler a fonte. As mensagens publicadas pelo contrato persistem sem TTL. O namespace padrão compartilhado é `platform-messaging`; os serviços que leem e publicam o catálogo devem usar o mesmo valor em `platform.messaging.cache.namespace`.

Contratos, configuração detalhada e exemplos estão no [guia oficial](https://github.com/BrunoBS/golden-platform/blob/docs/golden-platform-foundation/docs/libraries/modules/platform-messaging.md).
